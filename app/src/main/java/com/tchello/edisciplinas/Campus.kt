package com.tchello.edisciplinas

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.runtime.*
import com.tchello.edisciplinas.auth.*
import com.tchello.edisciplinas.moodle.*
import kotlinx.coroutines.*
import com.tchello.edisciplinas.ui.RuleDrafts
import java.time.Instant
import java.io.File

internal fun projectCourse(id:Long, title:String, sections:List<Section>): List<Entry> = buildList {
    sections.forEachIndexed { index,section ->
        val key = "$id:${section.id ?: "pos$index"}"
        val heading = section.title.ifBlank { if(index==0) "Geral" else "Seção ${section.number ?: index}" }
        val sectionLink = section.id?.let { "$SITE/course/section.php?id=$it" }
        if(section.summary.isNotBlank()) add(Entry("summary:$key",title,heading,heading,section.summary,
            link=sectionLink,kind="summary",courseId=id,sectionKey=key))
        for(mod in section.items) {
            val identity="usp:$id:${mod.id}"
            val label=mod.kind=="label"
            val link=mod.url ?: if (label) sectionLink else if (mod.kind in setOf("resource","folder","quiz","assign","forum","url","page","book","questionnaire","lesson","choice","wiki","workshop","h5pactivity"))
                "$SITE/mod/${mod.kind}/view.php?id=${mod.id}" else sectionLink
            val caption=mod.title.ifBlank { if (label) "Informações" else "Atividade" }
            add(Entry(identity,title,heading,caption,mod.description,
                date=mod.dueEpochSeconds?.let(Instant::ofEpochSecond),link=link,pdf=mod.pdf,kind=mod.kind,
                courseId=id,sectionKey=key,indent=mod.indent,modified=mod.modified,moduleId=mod.id,
                assignmentId=mod.instance.takeIf { mod.kind=="assign" },preview=mod.preview ?: mod.pdf,
                fileRevision=mod.fileRevision,fileBytes=mod.fileBytes))
            for (file in mod.files) {
                val fileId=java.util.UUID.nameUUIDFromBytes(file.address.toByteArray())
                add(Entry("$identity:$fileId",title,heading,file.title,caption,link=link,pdf=file.address.takeIf(::pdfAddress),kind="file",preview=file.address,
                    courseId=id,sectionKey=key,indent=mod.indent+1,modified=file.modified,
                    fileRevision=file.revision,fileBytes=file.bytes))
            }
        }
    }
}.distinctBy { it.id }

/** None of the browser targets (including the one-time launch URL) are saved to a Bundle. */
internal class Portal(val start:String, val signingIn:Boolean) {
    var resumed = false
    var seenIdp = false
    var forwarded = false
}

@OptIn(ExperimentalCoroutinesApi::class)
internal class Campus(private val app:Application,private val scope:CoroutineScope,
    private val reset:()->Unit,private val notice:(String)->Unit) {
    internal val api = courseClient(app)
    private val store = SessionStore(app)
    private val flow by lazy { MoodleMobileSso(SystemClock::elapsedRealtime) }
    private var access:String?=null
    private var generation=0L
    private var worker:Job?=null
    private var download:Job?=null
    private var owner by mutableStateOf<Long?>(null)
    var sectionNames by mutableStateOf<Map<Long,Map<String,String>>>(emptyMap());private set
    private var allRows = emptyMap<Long,List<Entry>>()
    var portal by mutableStateOf<Portal?>(null); private set
    var restoring by mutableStateOf(true); private set
    var syncing by mutableStateOf(false); private set
    var closing by mutableStateOf(false); private set
    var saving by mutableStateOf(false); private set
    var active by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var terms by mutableStateOf<Map<Period,List<Course>>>(emptyMap());private set
    var selected by mutableStateOf<Period?>(null);private set
    var refreshing by mutableStateOf(false);private set
    val courses get() = visibleCourses(offerings,watchRules)
    var names by mutableStateOf<Map<Long,String>>(emptyMap()); private set
    var catalog by mutableStateOf(StudyCatalog(emptyList())); private set
    var loaded by mutableStateOf<Set<Long>>(emptySet()); private set
    var failed by mutableStateOf<Set<Long>>(emptySet()); private set
    var favorites by mutableStateOf<Set<String>>(emptySet()); private set
    var opening by mutableStateOf<Long?>(null); private set
    var goCourses by mutableStateOf(false)
    val connected get() = owner != null

    private val drafts = mutableMapOf<SubmissionTarget, SubmissionSession>()
    fun submissionSession(course: Long, module: Long, assignment: Long): SubmissionSession? {
        val target = SubmissionTarget(course, module, assignment, owner ?: return null)
        if (closing || course !in names) return null
        return drafts.getOrPut(target) { SubmissionSession(this, target, scope) }
    }
    private fun releaseSubmission(entry: Entry?) {
        if (entry?.kind != "assign") return
        retireDrafts { it.course == entry.courseId && it.module == entry.moduleId &&
            it.assignment == entry.assignmentId && drafts[it]?.state?.let { state -> state.idle && !state.dirty } == true }
    }
    private fun retireDrafts(remove: (SubmissionTarget) -> Boolean) {
        drafts.keys.filter(remove).forEach { drafts.remove(it)?.retire() }
    }
    val locks get() = CampusLocks(closing, syncing, opening != null, saving, writingRule, refreshing)
    val canRefresh get() = active && locks.refresh
    var ruleDrafts by mutableStateOf(RuleDrafts())
    var editingCourse by mutableStateOf<Long?>(null)
    var permissionRule by mutableStateOf<Pair<Long, WatchRule>?>(null)
    var showingHidden by mutableStateOf(false)
    val editingRules get() = editingCourse != null || showingHidden || writingRule
    val courseOptions by derivedStateOf { courseLabels(courses) }
    private var expectedOwner: Long? = null
    private var loginPending = false
    private var accepting by mutableStateOf(false)
    private var accountGeneration = 0L
    val cancellable get() = active && !connected && syncing && !closing && !accepting

    fun cancelConnection() {
        if (!cancellable) return
        ++generation
        worker?.cancel()
        syncing = false; refreshing = false; opening = null
        error = "Conexão interrompida."
    }

    fun restore() {
        worker=scope.launch {
            val token = try { withContext(Dispatchers.IO) { store.read() } }
                catch (e:CancellationException) { throw e }
                catch (_:Exception) { error="Não foi possível recuperar a sessão. Entre novamente.";null }
            restoring=false
            if(token!=null) connect(token,false)
        }
    }
    fun signIn() {
        if (syncing || restoring || closing || portal!=null || active) return
        error=null
        portal=Portal(flow.begin().url,true)
    }
    fun closePortal() {
        flow.cancel();portal=null
    }
    var reportCourse by mutableStateOf<Long?>(null);private set
    var reading by mutableStateOf<Entry?>(null);private set
    var gradeRead by mutableStateOf<LastRead<GradeReport>?>(null)
    private var forumRead: ForumReading? = null
    fun forumReading(e: Entry): ForumReading = forumRead?.takeIf { it.course == e.courseId && it.module == e.moduleId }
        ?: ForumReading(e.courseId, e.moduleId).also { forumRead = it }
    fun releaseDetail(e: Entry?) {
        releaseSubmission(e)
        if (e?.kind == "forum") forumRead = null
    }
    fun closeSheet() { reportCourse=null;gradeRead=null;reading=null;attachmentParent=null }
    fun showGrades(id:Long) { if(connected && id in names && !closing) { if (reportCourse != id) gradeRead = null; reportCourse=id } }
    fun read(e:Entry) {
        if(connected && e.preview!=null && e.courseId in names && e in catalog.entries) reading=e
    }
    private var watches:WatchStore?=null
    private val scanning=mutableMapOf<Long,Job>()
    var watchRules by mutableStateOf<Map<Long,WatchRule>>(emptyMap());private set
    var updates by mutableStateOf<List<News>>(emptyList());private set
    val updatedFiles by derivedStateOf {
        updates.asSequence().filter { it.fileUpdated && !it.read }.mapNotNull { it.entryId }.toSet()
    }
    var writingRule by mutableStateOf(false);private set
    var watchFailures by mutableStateOf<Set<Long>>(emptySet());private set
    var checking by mutableStateOf<Set<Long>>(emptySet());private set
    var notificationCourse by mutableStateOf<Long?>(null)
    val offerings get()=terms[selected].orEmpty()
    fun reloadNews() {
        val db=watches?:return
        scope.launch {
            try {
                val feed=withContext(cacheWorker){db.feed()}
                if(db===watches){
                    updates=feed
                }
            }
            catch(e:CancellationException){throw e}catch(_:Exception){if(db===watches)notice("Não foi possível abrir as novidades.")}
        }
    }
    fun markNews(ids:Set<String>) {
        val db=watches?:return
        scope.launch {
            try { val feed=withContext(cacheWorker){db.markRead(ids);db.feed()};if(db===watches)updates=feed }
            catch(e:CancellationException){throw e}catch(_:Exception){if(db===watches)notice("Não foi possível marcar como lida.")}
        }
    }
    fun configure(id:Long,rule:WatchRule) {
        if(!locks.visibility || !ruleDrafts.canClose || !connected)return
        val db=watches?:return
        val before=watchRules[id]?:WatchRule()
        if(offerings.none { it.id==id }) {
            // The editor may manage existing alerts in other enrolled terms,
            // never reveal hidden courses or create cross-term subscriptions.
            if(refreshing || before.hidden || rule.hidden || before.notify.isEmpty() ||
                terms.values.none { rows -> rows.any { it.id==id } }) return
        }
        val visibility=before.hidden!=rule.hidden
        if (visibility && rule != before.copy(hidden = !before.hidden)) return
        if (ruleDrafts.edits[id]?.original?.let { it != before } == true) return
        ruleDrafts = ruleDrafts.start(id, rule)
        writingRule=true
        scanning.remove(id)?.cancel();checking=checking-id;watchFailures=watchFailures-id
        scope.launch {
            try {
                val (rules,feed)=withContext(cacheWorker) {
                    if (visibility) db.visibility(id, rule.hidden) else db.set(id, rule)
                    db.preferences()
                }
                if(db!==watches)return@launch
                val saved = rules[id] ?: WatchRule()
                check(saved == rule)
                watchRules=rules;updates=feed
                ruleDrafts = ruleDrafts.finished(id, saved)
                if (editingCourse == id) editingCourse = null
                if (visibility) showingHidden = false
                val scheduled = runCatching {
                    Changes.ruleChanged(app,id)
                    Changes.schedule(app,rules)
                }.getOrDefault(false)
                val blocked = !saved.hidden && saved.notify.isNotEmpty() &&
                    !runCatching { Changes.enabled(app) }.getOrDefault(false)
                notice(when {
                    !scheduled -> "Preferência salva. Não foi possível agendar os avisos."
                    blocked -> "Preferência salva. Notificações bloqueadas pelo Android."
                    saved.hidden -> "Disciplina oculta. Acompanhamento pausado."
                    visibility -> "Disciplina reexibida."
                    else -> "Preferências salvas."
                })
                if(visibility) {
                    knownFresh -= id
                    lastCheck.remove(id)
                    worker?.cancel();foreground?.cancel()
                    val token=access?:return@launch;val epoch=++generation
                    refreshing=false;syncing=true
                    worker=scope.launch {
                        try { showPeriod(selected,epoch);syncCourses(epoch,token) }
                        finally {if(epoch==generation)syncing=false}
                    }
                } else scanCourse(id)
            }catch(e:CancellationException){throw e}catch(_:Exception){if(db===watches)notice("Não foi possível salvar a preferência.")}
            finally {
                if (db === watches) {
                    ruleDrafts = ruleDrafts.finished(id, null)
                    writingRule = false
                }
            }
        }
    }
    private val lastCheck=mutableMapOf<Long,Long>()
    fun checkNow(force:Boolean=false) {
        val token=access?:return
        if(syncing || closing || saving || writingRule || reading!=null || portal!=null || reportCourse!=null)return
        val now=SystemClock.elapsedRealtime()
        val epoch=generation
        for(id in names.keys) {
            val rule=watchRules[id]?:continue
            if(rule.hidden || rule.follow.isEmpty() || id in checking || id in fetching)continue
            if(!force && now-(lastCheck[id]?:-60000L)<60000L)continue
            lastCheck[id]=now
            if(rule.follow.all {it==WatchKind.GRADE})scanCourse(id)
            else scope.launch { retrieve(id,epoch,token) }
        }
    }
    private fun scanCourse(id:Long) {
        val db=watches?:return;val token=access?:return;val user=owner?:return
        if(watchRules[id]?.let { !it.hidden && it.follow.isNotEmpty() }!=true || id !in names)return
        val rows=allRows[id]?.takeIf {id in knownFresh}
        val stamp=Changes.stamp
        scanning.remove(id)?.cancel()
        lastCheck[id]=SystemClock.elapsedRealtime()
        checking=checking+id
        val scan=scope.launch(start=CoroutineStart.LAZY) {
            try {
                val ok=withContext(Dispatchers.IO) {Changes.scan(app,api,token,user,db,id,rows,false,stamp)}
                if(db===watches) {
                    watchFailures=if(ok)watchFailures-id else watchFailures+id
                    Changes.record(app,stamp,ok && watchFailures.isEmpty(),false);reloadNews()
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){if(db===watches)watchFailures=watchFailures+id}
            finally {if(scanning[id]===coroutineContext[Job]){scanning.remove(id);checking=checking-id}}
        }
        scanning[id]=scan;scan.start()
    }
    private var attachmentParent:String?=null
    fun readAttachment(e:Entry,url:String,title:String) {
        if(e.kind !in setOf("forum","assign","page") || e !in catalog.entries || !connected || closing)return
        val normalized=url.replaceFirst("$SITE/pluginfile.php/","$SITE/webservice/pluginfile.php/")
        if(!attachmentAllowed(e.kind,normalized)){notice("Formato de anexo não suportado.");return}
        val identity=java.util.UUID.nameUUIDFromBytes(normalized.toByteArray())
        attachmentParent=e.id
        reading=e.copy(id="${e.id}:attachment:$identity",title=title,preview=normalized,
            pdf=normalized.takeIf(::pdfAddress),kind="attachment",modified=0,fileRevision=null,fileBytes=null)
    }
    private fun canRead(e:Entry)=e in catalog.entries || (e.kind=="attachment" && reading===e && attachmentParent in catalog.ids)
    internal suspend fun <A> scoped(id:Long,fetch:(String,Long)->A):A = withContext(Dispatchers.Main.immediate) {
        val epoch=generation; val token=requireNotNull(access);val user=requireNotNull(owner)
        check(id in names && !closing)
        val result=try { withContext(Dispatchers.IO) { runInterruptible { fetch(token,user) } } }
        catch(e:MoodleException) {
            if(epoch==generation && e.reason==MoodleException.Reason.AUTHENTICATION) fail(e)
            throw e
        }
        if(epoch!=generation || user!=owner)throw CancellationException("Sessão alterada")
        result
    }
    suspend fun grades(id:Long): GradeReport = scoped(id) { token,user -> api.grades(token,id,user) }
    suspend fun attempt(e:Entry):Attempt {
        val id=e.assignmentId ?:return Attempt()
        return scoped(requireNotNull(e.courseId)) { token,user -> api.attempt(token,id,user) }
    }
    private val ahead=PdfAhead(scope)
    fun preparePdf(e:Entry) {
        if(!connected || closing || e.pdf==null || e.kind !in setOf("resource","file") || e !in catalog.entries)return
        if((e.fileBytes?:0L)>PdfAhead.LIMIT)return
        if(app.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered)return
        ahead.start(e){ sink ->
            val shelf=documents?:return@start
            scoped(requireNotNull(e.courseId)) {token,_ ->
                shelf.copy(e,sink) { out ->api.downloadPreview(token,e.pdf,out,PdfAhead.LIMIT.toLong()) }
            }
        }
    }
    suspend fun content(e:Entry,sink:java.io.OutputStream) = withContext(Dispatchers.Main.immediate) {
        val acknowledge=loadContent(e,sink)
        acknowledge()
    }
    // The reader can acknowledge the transfer immediately. An export must wait
    // for the provider, not just the private staging file. Invoke on Main only.
    private suspend fun loadContent(e:Entry,sink:java.io.OutputStream):()->Unit = withContext(Dispatchers.Main.immediate) {
        val shelf=requireNotNull(documents)
        val epoch=generation
        // Capture the receipts before suspending. A newer version arriving during a
        // transfer must remain unread, and a failed transfer must not clear the badge.
        val receipts=updates.filter { it.fileUpdated && !it.read && it.courseId==e.courseId && it.entryId==e.id }.mapTo(hashSetOf()) { it.id }
        fun acknowledgeVersion() {
            if(receipts.isNotEmpty() && epoch==generation && canRead(e))markNews(receipts)
        }
        if(e.pdf!=null && canRead(e) && ahead.copy(e,sink)) {
            if(epoch!=generation || !canRead(e))throw CancellationException("Sessão alterada")
            return@withContext ::acknowledgeVersion
        }
        check(canRead(e))
        scoped(requireNotNull(e.courseId)) { token,_ ->
            // Feedback files may be replaced at a stable URL without a revision.
            val address=requireNotNull(e.preview)
            if(e.kind=="attachment") api.downloadPreview(token,address,sink)
            else shelf.copy(e,sink) { out -> api.downloadPreview(token,address,out) }
        }
        ::acknowledgeVersion
    }
    fun web(url:String = "$SITE/my/") {
        require(officialHost(url)==MOODLE_HOST)
        if (!closing) portal=Portal(url,false)
    }
    fun receive(view:Portal, raw:String, main:Boolean, redirect:Boolean) {
        if (view !== portal || !view.signingIn || !main) return
        val candidate = flow.fromEmbeddedRedirect(raw,main,redirect)
        closePortal()
        if(candidate==null) { error="Login não confirmado. Tente de novo ou abra o portal.";return }
        connect(candidate.token,true)
    }
    private var index:FastIndex?=null
    private var documents:FileShelf?=null
    private var roster:Enrollment?=null
    private val cacheWorker = Dispatchers.IO.limitedParallelism(1)
    private var knownFresh by mutableStateOf<Set<Long>>(emptySet())
    private val copiesRoot get()=File(app.noBackupFilesDir,"saved-copies-v1")
    private var copyStore:SavedCopyStore?=null
    private var savedCopies by mutableStateOf(SavedCopies())
    var localCopy by mutableStateOf(false);private set

    fun refresh() { if (canRefresh) access?.let { connect(it,loginPending) } }
    private fun connect(token:String, fresh:Boolean) {
        val epoch=++generation
        active=true;syncing=true;refreshing=true;error=null
        access=token;loginPending=fresh;accepting=false
        val account = accountGeneration
        worker=scope.launch {
            try {
                // Validation and encrypted local recovery overlap. Never await the network to paint a known session.
                val request=async(Dispatchers.IO) {
                    guardedEnrollment(Dispatchers.Main.immediate, { api.enrollment(token) }) { result ->
                        if (account == accountGeneration && access == token) {
                            val rejected = (result.exceptionOrNull() as? Exception)?.deniesAccess() == true
                            val actual = result.getOrNull()?.owner
                            when (connectionDecision(epoch != generation, rejected, expectedOwner, actual)) {
                                ConnectionDecision.REVOKE -> { logout(); notice("Acesso não confirmado. Entre novamente.") }
                                ConnectionDecision.STOP -> throw CancellationException("Conexão interrompida")
                                ConnectionDecision.ACCEPT -> if (actual != null) expectedOwner = actual
                            }
                        }
                    }
                }
                val disk=index ?: withContext(Dispatchers.IO) { FastIndex(File(app.cacheDir,"courses07"),token) }.also {index=it}
                if(!fresh && owner==null) {
                    val saved=withContext(cacheWorker) { disk.enrollment() }
                    if(saved!=null && epoch==generation) {
                        if (expectedOwner != null && expectedOwner != saved.owner) { logout(); return@launch }
                        expectedOwner = saved.owner
                        localCopy=true
                        adopt(saved,token,epoch,false)
                    }
                }
                val enrollment=request.await().getOrThrow()
                if(epoch!=generation)return@launch
                if (owner!=null && owner!=enrollment.owner) { logout();return@launch }
                val previous=roster
                accepting = true
                if(fresh) {
                    try { withContext(Dispatchers.IO) { store.save(token) } }
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){ notice("A sessão termina ao fechar o app.") }
                }
                if(epoch!=generation)return@launch
                loginPending = false
                scope.launch(cacheWorker) {
                    if(previous!=enrollment)disk.saveEnrollment(enrollment)
                    if(previous!=null && previous!=enrollment) {
                        val keep=enrollment.courses.mapTo(hashSetOf()){it.id}
                        previous.courses.filterNot {it.id in keep}.forEach {disk.forget(previous.owner,it.id)}
                    }
                }
                knownFresh=emptySet();sectionNames=emptyMap()
                if(previous!=enrollment) adopt(enrollment,token,epoch,fresh)
                if(epoch!=generation)return@launch
                localCopy=false;refreshing=false
                syncCourses(epoch,token)
            } catch(e:CancellationException){throw e}
              catch(e:Exception){ if(epoch==generation) fail(e) }
            finally { if(epoch==generation) {syncing=false;refreshing=false;opening=null;accepting=false} }
        }
    }
    private suspend fun adopt(enrollment:Enrollment,token:String,epoch:Long,fresh:Boolean) {
        val groups=withContext(Dispatchers.Default){groupTerms(enrollment.courses)}
        if(epoch!=generation)return
        val period=selected?.takeIf { it in groups } ?: defaultPeriod(groups,java.time.LocalDate.now(uspZone))
        val old=roster
        if(documents==null) documents=FileShelf(File(app.cacheDir,"read07"),sessionKey(token,"files/${enrollment.owner}"))
        if(old!=null) {
            val retained = enrollment.courses.mapTo(hashSetOf()) { it.id }
            allRows = allRows.filterKeys { it in retained }
        }
        if(copyStore==null) {
            val (db,history)=withContext(cacheWorker) {
                val copies=SavedCopyStore(copiesRoot,sessionKey(token,"saved-copies/${enrollment.owner}"))
                copies to copies.read()
            }
            if(epoch!=generation)return
            copyStore=db;savedCopies=history
        }
        if(watches==null) {
            val db=tracking(app,token,enrollment.owner)
            val stored=withContext(cacheWorker) { runCatching { db.preferences() }.getOrNull() }
            if(epoch!=generation)return
            watches=db
            if (stored != null) {
                watchRules = stored.rules; updates = stored.feed; favorites = stored.favorites
                if (!runCatching { Changes.schedule(app, watchRules) }.getOrDefault(false))
                    notice("Não foi possível agendar a verificação dos avisos.")
            } else notice("Não foi possível ler os salvos e as preferências das disciplinas.")
        }
        val enrolled = enrollment.courses.mapTo(hashSetOf()) { it.id }
        retireDrafts { it.course !in enrolled }
        ruleDrafts = ruleDrafts.enrolled(enrolled)
        if (editingCourse !in enrolled) { editingCourse = null; permissionRule = null }
        owner=enrollment.owner;terms=groups;roster=enrollment
        if(fresh)goCourses=true
        showPeriod(period,epoch)
    }
    private fun fail(e:Exception) {
        if(e.deniesAccess()) {
            logout();notice("Acesso não confirmado. Entre novamente.");return
        }
        localCopy=connected
        error=if(e is MoodleException) e.reason.description else "O e-Disciplinas não respondeu. Tente de novo."
    }
    fun switchPeriod(period:Period) {
        if(period !in terms || period==selected || refreshing || closing || saving || writingRule) return
        val token=access?:return
        worker?.cancel(); foreground?.cancel()
        val epoch=++generation
        worker=scope.launch {
            syncing=true
            try { showPeriod(period,epoch);syncCourses(epoch,token) }
            finally { if(epoch==generation)syncing=false }
        }
    }
    private suspend fun showPeriod(period:Period?,epoch:Long) {
        val rows=visibleCourses(terms[period].orEmpty(),watchRules)
        val titles=courseTitles(rows)
        if (selected != period) {
            ahead.clear(); closeSheet(); reset()
            loaded = emptySet(); catalog = StudyCatalog(emptyList())
        } else if (titles != names) {
            // An unrelated course can change the suffix of an open course. Retain by ID only.
            ahead.clear()
            if (reportCourse?.let { it !in titles } == true || reading?.let { it.courseId !in titles } == true) closeSheet()
            loaded = loaded.intersect(titles.keys)
            catalog = StudyCatalog(relabelEntries(catalog.entries, titles))
        }
        opening=null;selected=period;error=null;failed=emptySet();fetching.clear();names=titles
        val user=owner?:return
        val disk=index
        val memory=allRows
        val data=withContext(cacheWorker) {
            val found=mutableMapOf<Long,List<Entry>>()
            for(c in rows){
                ensureActive()
                val items=memory[c.id] ?: disk?.course(user,c) ?:continue
                val label=titles.getValue(c.id)
                found[c.id]=if(items.isNotEmpty() && items.first().course!=label) items.map {it.copy(course=label)} else items
            }
            found to StudyCatalog(found.values.flatten())
        }
        if(epoch!=generation)return
        allRows=allRows+data.first;loaded=data.first.keys;catalog=data.second
    }
    private suspend fun syncCourses(epoch:Long, token:String) {
        if(epoch!=generation)return
        fetching.clear();failed=emptySet()
        val remaining=courses.map {it.id}.filterNot {it in knownFresh && it in loaded}
            .sortedBy {if(it !in loaded)0 else if(watchRules[it]?.follow?.isNotEmpty()==true)1 else 2}.toMutableList()
        try {
            coroutineScope {
                repeat(minOf(3,remaining.size)) { launch {
                    while (isActive && epoch==generation && remaining.isNotEmpty()) {
                        val preferred=opening
                        val id=if(preferred!=null && remaining.remove(preferred)) preferred else remaining.removeAt(0)
                        retrieve(id,epoch,token)
                    }
                } }
            }
        } finally { if(epoch==generation)opening=null }
    }
    private val fetching = mutableStateMapOf<Long,Long>()
    val checkingNow get()=checking.isNotEmpty() || fetching.keys.any {watchRules[it]?.follow?.isNotEmpty()==true}
    private var foreground:Job?=null
    fun select(id:Long) {
        val token=access?:return
        if(id !in names || (id in loaded && id !in failed) || id in fetching || closing) return
        if(refreshing){opening=id;return}
        if (syncing && id !in failed) { opening=id;return }
        val epoch=generation
        foreground?.cancel()
        foreground=scope.launch { opening=id; try { retrieve(id,epoch,token) } finally { if (epoch==generation && opening==id) opening=null } }
    }
    private val contentWorker = Dispatchers.IO.limitedParallelism(3)
    private val publication=kotlinx.coroutines.sync.Mutex()
    private suspend fun publish(epoch:Long) {
        publication.lock()
        try {
            if(epoch!=generation) return
            val snapshot=allRows
            val ids=names.keys.toList()
            val result=withContext(Dispatchers.Default) { StudyCatalog(ids.flatMap { snapshot[it].orEmpty() }) }
            if(epoch==generation) {catalog=result;loaded=ids.filterTo(mutableSetOf()) { it in snapshot }}
        } finally { publication.unlock() }
    }
    private suspend fun retrieve(id:Long, epoch:Long, token:String) {
        val name=names[id]?:return
        if(epoch!=generation || id in fetching)return
        fetching[id]=epoch
        knownFresh-=id
        failed=failed-id
        try {
            val course=courses.firstOrNull {it.id==id}?:return
            val user=owner?:return
            val (rows,topics)=withContext(contentWorker) { runInterruptible {
                val all=api.materials(token,id)
                val labels=all.mapIndexedNotNull { index,section ->
                    section.id?.let { sid -> "$id:$sid" to section.title.ifBlank { if(index==0) "Geral" else "Seção ${section.number ?: index}" } }
                }.toMap()
                projectCourse(id,name,all) to labels
            } }
            if (generation!=epoch)return
            retireDrafts { target -> target.course == id && rows.none { row ->
                row.kind == "assign" && row.moduleId == target.module &&
                    (row.assignmentId == null || row.assignmentId == target.assignment)
            } }
            sectionNames=sectionNames+(id to topics)
            val disk=index
            val previous=allRows[id]
            if(previous==null || withContext(Dispatchers.Default){previous!=rows}) {
                if(generation!=epoch)return
                scope.launch(cacheWorker) {disk?.saveCourse(user,course,rows)}
                if(reading?.let {it.courseId==id && it !in rows && rows.none { parent -> parent.id==attachmentParent }}==true)closeSheet()
                allRows=allRows+(id to rows)
                publish(epoch)
            }
            if(epoch==generation){knownFresh+=id;scanCourse(id)}
        } catch(e:CancellationException){throw e}
          catch(e:Exception){if(epoch==generation){
              failed=failed+id
              if(watchRules[id]?.follow?.isNotEmpty()==true) {
                  watchFailures=watchFailures+id;Changes.record(app,Changes.stamp,false,false)
              }
              if(e is MoodleException && e.reason==MoodleException.Reason.AUTHENTICATION) fail(e)
              else if(e is MoodleException && e.reason==MoodleException.Reason.PERMISSION) {
                  retireDrafts { it.course == id }
                  val disk=index;val user=owner
                  if(user!=null)scope.launch(cacheWorker){disk?.forget(user,id)}
                  if(reading?.courseId==id || reportCourse==id)closeSheet()
                  sectionNames=sectionNames-id;allRows=allRows-id;knownFresh-=id;publish(epoch)
              }
          }}
        finally { if(epoch==generation) {fetching.remove(id);if(opening==id)opening=null} }
    }
    fun toggle(id: String) {
        val db = watches ?: return
        if (!connected || closing || id !in catalog.ids) return
        if (id.startsWith("summary:") && ":pos" in id) {
            notice("Esta seção não tem identificador estável. Salve o material desejado.")
            return
        }
        scope.launch {
            try {
                val saved = withContext(cacheWorker) { db.toggleFavorite(id) }
                if (db === watches) favorites = saved
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { if (db === watches) notice("Não foi possível alterar os salvos. Tente novamente.") }
        }
    }
    // Observable, no file or provider access during composition. Only a completed
    // course refresh can promote a receipt restored beside the cached catalog.
    fun savedCopyLabel(e:Entry):String? = savedCopies.label(e,
        !refreshing && !localCopy && e.courseId in knownFresh && e.courseId !in failed)

    // Compatibility for the shared SAF picker, originally PDF-only.
    fun savePdf(item:Entry,destination:Uri) = saveCopy(item,destination)

    fun saveCopy(item:Entry,destination:Uri) {
        val db=copyStore ?: return
        val epoch=generation
        if(saving || closing || !connected || !canRead(item) || destination.scheme!="content")return
        val type=previewType(item.preview ?: return) ?: return
        saving=true
        download=scope.launch {
            try {
                val (receipt,acknowledge)=withContext(Dispatchers.IO) {
                    val file=File.createTempFile("usp-", ".part",app.cacheDir)
                    try {
                        val pending=file.outputStream().use { sink -> loadContent(item,sink) }
                        val resolver=app.contentResolver
                        verifiedCopy(item,file,{resolver.openOutputStream(destination,"wt")},
                            {resolver.openInputStream(destination)}) { ensureActive() } to pending
                    } finally { file.delete() }
                }
                if(epoch!=generation || db!==copyStore)return@launch
                acknowledge()
                val updated=try { withContext(cacheWorker) { ensureActive();db.record(receipt) } }
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){
                        if(db===copyStore)notice("Cópia salva, mas não foi possível registrar a versão.")
                        return@launch
                    }
                if(db===copyStore) {
                    savedCopies=updated
                    notice(if(type==PreviewType.PDF) "PDF salvo." else "Cópia salva.")
                }
            } catch(e:CancellationException){throw e}
              catch(_:Exception){if(db===copyStore)notice("Cópia não verificada. Confira o arquivo salvo.")}
            finally { saving=false }
        }
    }
    fun logout() {
        if(closing)return
        ++accountGeneration;loginPending=false;accepting=false;expectedOwner=null
        retireDrafts { true }
        editingCourse=null;permissionRule=null;showingHidden=false;writingRule=false;ruleDrafts=RuleDrafts()
        ahead.clear();++generation;closing=true;worker?.cancel();foreground?.cancel();download?.cancel();closePortal();closeSheet()
        syncing=false;refreshing=false;terms=emptyMap();selected=null;access=null;owner=null;opening=null;goCourses=false;names=emptyMap();loaded=emptySet();failed=emptySet();fetching.clear()
        favorites=emptySet();allRows=emptyMap();catalog=StudyCatalog(emptyList());active=false;error=null;reset()
        copyStore=null;savedCopies=SavedCopies()
        watches=null;updates=emptyList();watchRules=emptyMap();watchFailures=emptySet()
        scanning.values.toList().forEach {it.cancel()};scanning.clear();lastCheck.clear();checking=emptySet();notificationCourse=null
        val alertsStopped = Changes.stop(app)
        val oldIndex=index;val oldFiles=documents
        index=null;documents=null;roster=null;knownFresh=emptySet();sectionNames=emptyMap();localCopy=false
        scope.launch {
            withContext(NonCancellable) {
                val filesRemoved = withContext(Dispatchers.IO) {
                    cleanAccountData(
                        { store.clear() },
                        { SavedCopyStore.clear(copiesRoot) },
                        { WatchStore.clearAll(File(app.noBackupFilesDir, "tracking08")) },
                        { oldIndex?.clear() }, { oldFiles?.clear() },
                        // Before adoption the account stores may not yet have a live handle.
                        { check(File(app.cacheDir, "courses07").deleteRecursively()) },
                        { check(File(app.cacheDir, "read07").deleteRecursively()) }
                    )
                }
                val webRemoved = cleanAccountData({ WebStorage.getInstance().deleteAllData() })
                fun finish(cookiesCleared: Boolean) {
                    if (!alertsStopped || !filesRemoved || !webRemoved || !cookiesCleared) {
                        error = "Não foi possível limpar a sessão por completo. Apague os dados do app em Ajustes do Android."
                        notice(requireNotNull(error))
                    }
                    closing = false
                }
                try {
                    val cookies = CookieManager.getInstance()
                    // false also means there were no cookies. Verify the final state instead.
                    cookies.removeAllCookies {
                        finish(cleanAccountData({ cookies.flush(); check(!cookies.hasCookies()) }))
                    }
                } catch (_: Exception) { finish(false) }
            }
        }
    }
}