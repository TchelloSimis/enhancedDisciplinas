package com.tchello.edisciplinas

import android.net.Uri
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
internal class Campus(private val io: CampusIo,private val scope:CoroutineScope,
    private val reset:()->Unit,private val notice:(String)->Unit) {
    internal val api = io.api
    private val checks = io.checks
    private val flow by lazy { MoodleMobileSso(io::elapsed) }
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
    val courses get() = if (preferencesReady) visibleCourses(offerings,watchRules) else emptyList()
    var names by mutableStateOf<Map<Long,String>>(emptyMap()); private set
    var catalog by mutableStateOf(StudyCatalog(emptyList())); private set
    var loaded by mutableStateOf<Set<Long>>(emptySet()); private set
    var failed by mutableStateOf<Set<Long>>(emptySet()); private set
    var favorites by mutableStateOf<Set<String>>(emptySet()); private set
    var opening by mutableStateOf<Long?>(null); private set
    var goCourses by mutableStateOf(false)
    val connected get() = owner != null

    private val drafts = mutableMapOf<SubmissionTarget, SubmissionSession>()
    private fun SubmissionTarget.matches(row: Entry) = row.kind == "assign" && row.courseId == course &&
        row.moduleId == module && row.assignmentId == assignment
    internal fun listed(target: SubmissionTarget) = !closing && owner == target.user && target.course in names &&
        watches?.permits(target.course) == true && allRows[target.course].orEmpty().any { target.matches(it) }
    fun submissionSession(course: Long, module: Long, assignment: Long): SubmissionSession? {
        val target = SubmissionTarget(course, module, assignment, owner ?: return null)
        val db = watches ?: return null
        val stamp = checks.stamp
        val revision = db.revision(course, WatchKind.MATERIAL)
        if (!listed(target) || !checks.active(stamp)) return null
        return drafts.getOrPut(target) {
            // Bind the original authorization, not the one in effect when IO resumes.
            // No reads of UI state or waiting for Main at the write boundary.
            SubmissionSession(this, target, scope) {
                checks.active(stamp) && db.permits(course) && db.revision(course, WatchKind.MATERIAL) == revision
            }
        }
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
    internal fun owns(token: String) = scope.isActive && access == token && !closing
    internal fun rejectAccess() { logout(); notice("Acesso não confirmado. Entre novamente.") }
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
        val stamp = checks.stamp
        worker=scope.launch {
            val token = try { withContext(Dispatchers.IO) { io.readToken() } }
                catch (e:CancellationException) { throw e }
                catch (_:Exception) { error="Não foi possível recuperar a sessão. Entre novamente.";null }
            restoring=false
            if (token != null && stamp == checks.stamp) connect(token, false)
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
        if (e?.kind == "forum" && forumRead?.course == e.courseId && forumRead?.module == e.moduleId)
            forumRead = null
    }
    fun closeSheet() { reportCourse=null;gradeRead=null;reading=null;attachmentParent=null;attachmentKind=null }
    fun showGrades(id:Long) { if(connected && id in names && !closing) { if (reportCourse != id) gradeRead = null; reportCourse=id } }
    fun read(e:Entry) {
        if(connected && e.preview!=null && e.courseId in names && e in catalog.entries) reading=e
    }
    private var watches by mutableStateOf<WatchStore?>(null)
    val preferencesReady get() = watches != null
    private var staleRule = false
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
    private fun receiveFeed(db: WatchStore, feed: List<News>) {
        if (db === watches) updates = feed.filter { db.permits(it) && watchRules[it.courseId]?.hidden == false }
    }
    internal fun denied(id: Long, kind: WatchKind, module: Long? = null) {
        watchFailures = watchFailures + id
        updates = updates.filterNot { it.courseId == id && (kind == WatchKind.MATERIAL ||
            it.kind == kind && (module == null || it.entryId == "usp:$id:$module")) }
        if (kind == WatchKind.GRADE && reportCourse == id) gradeRead = null
        if (kind == WatchKind.FORUM || kind == WatchKind.MATERIAL) {
            val reader = forumRead
            if (reader != null && reader.course == id && (module == null || reader.module == module)) {
                // A reattachment before the detail closes must see the revoked reader too.
                reader.revoke()
            }
            if (kind == WatchKind.FORUM && reading?.courseId == id &&
                (module == null || reading?.moduleId == module) && attachmentKind == "forum") closeSheet()
        }
        if (kind != WatchKind.MATERIAL) return
        if (id in names) failed += id
        retireDrafts { it.course == id }
        val disk = index; val user = owner
        if (user != null) scope.launch(cacheWorker) { disk?.forget(user, id) }
        if (reading?.courseId == id || reportCourse == id) closeSheet()
        ahead.clear(); sectionNames -= id; allRows -= id; knownFresh -= id; loaded -= id
        catalog = StudyCatalog(catalog.entries.filterNot { it.courseId == id })
    }
    fun reloadNews() {
        val db=watches?:return
        scope.launch {
            try {
                val feed=withContext(cacheWorker){db.preferences().feed}
                if(db===watches){
                    receiveFeed(db, feed)
                }
            }
            catch(e:CancellationException){throw e}catch(_:Exception){if(db===watches)notice("Não foi possível abrir as novidades.")}
        }
    }
    fun markNews(ids:Set<String>) {
        val db=watches?:return
        scope.launch {
            try { val feed=withContext(cacheWorker){db.markRead(ids);db.preferences().feed};if(db===watches)receiveFeed(db, feed) }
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
                    if (visibility) db.visibility(id, rule.hidden, before) else db.set(id, rule, before)
                    db.preferences()
                }
                if(db!==watches)return@launch
                val saved = rules[id] ?: WatchRule()
                check(saved == rule)
                watchRules=rules;receiveFeed(db, feed)
                ruleDrafts = ruleDrafts.finished(id, saved)
                if (editingCourse == id) editingCourse = null
                if (visibility) showingHidden = false
                val scheduled = runCatching {
                    checks.ruleChanged(io, id)
                    io.schedule(rules)
                }.getOrDefault(false)
                val blocked = !saved.hidden && saved.notify.isNotEmpty() &&
                    !runCatching { io.allowed() }.getOrDefault(false)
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
            } catch (e: CancellationException) { throw e }
            catch (e: WatchStore.RuleChanged) {
                if (db === watches) {
                    staleRule = true
                    notice("As preferências mudaram. Feche a edição e atualize as disciplinas.")
                }
            } catch (_: Exception) { if (db === watches) notice("Não foi possível salvar a preferência.") }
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
        val now=io.elapsed()
        val epoch=generation
        for(id in names.keys) {
            val rule=watchRules[id]?:continue
            if(rule.hidden || rule.follow.isEmpty() || id in checking || id in fetching)continue
            if(!force && now-(lastCheck[id]?:-60000L)<60000L)continue
            lastCheck[id]=now
            if(rule.follow.all {it==WatchKind.GRADE} && watches?.permits(id)==true)scanCourse(id)
            else scope.launch { retrieve(id,epoch,token) }
        }
    }
    private fun scanCourse(id:Long) {
        val db=watches?:return;val token=access?:return;val user=owner?:return
        if(watchRules[id]?.let { !it.hidden && it.follow.isNotEmpty() }!=true || id !in names)return
        val rows=allRows[id]?.takeIf {id in knownFresh}
        val stamp=checks.stamp
        scanning.remove(id)?.cancel()
        lastCheck[id]=io.elapsed()
        checking=checking+id
        val scan=scope.launch(start=CoroutineStart.LAZY) {
            try {
                val ok=withContext(Dispatchers.IO) {checks.scan(io,token,user,db,id,rows,false,stamp)}
                val feed = withContext(cacheWorker) { db.preferences().feed }
                if(db===watches) {
                    receiveFeed(db, feed)
                    watchFailures=if(ok)watchFailures-id else watchFailures+id
                    io.record(stamp,ok && watchFailures.isEmpty())
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (db === watches) {
                    watchFailures += id
                    runCatching { io.record(stamp, false) }
                }
            }
            finally {if(scanning[id]===coroutineContext[Job]){scanning.remove(id);checking=checking-id}}
        }
        scanning[id]=scan;scan.start()
    }
    private var attachmentParent:String?=null
    private var attachmentKind:String?=null
    fun readAttachment(e:Entry,url:String,title:String) {
        if(e.kind !in setOf("forum","assign","page") || e !in catalog.entries || !connected || closing)return
        if (e.kind == "forum" && forumRead?.let {
                !it.revoked && it.course == e.courseId && it.module == e.moduleId && it.selected != null
            } != true) return
        val normalized=url.replaceFirst("$SITE/pluginfile.php/","$SITE/webservice/pluginfile.php/")
        if(!attachmentAllowed(e.kind,normalized)){notice("Formato de anexo não suportado.");return}
        val identity=java.util.UUID.nameUUIDFromBytes(normalized.toByteArray())
        attachmentParent=e.id
        attachmentKind=e.kind
        reading=e.copy(id="${e.id}:attachment:$identity",title=title,preview=normalized,
            pdf=normalized.takeIf(::pdfAddress),kind="attachment",modified=0,fileRevision=null,fileBytes=null)
    }
    private fun canRead(e:Entry)=e in catalog.entries || (e.kind=="attachment" && reading===e && attachmentParent in catalog.ids)
    internal suspend fun <A> scoped(id: Long, kind: WatchKind? = null, module: Long? = null,
                                    fetch: (String, Long) -> A): A = withContext(io.main) {
        val epoch=generation; val token=requireNotNull(access);val user=requireNotNull(owner)
        val db = requireNotNull(watches)
        val stamp = checks.stamp
        val revision = kind?.let { db.revision(id, it, module) }
        check(id in names && !closing && db.permits(id))
        val result = try { withContext(Dispatchers.IO) {
            if (kind == null) runInterruptible { fetch(token, user) }
            else checks.fetch(io, stamp, token, db, id, kind, revalidate = kind == WatchKind.GRADE, module = module) { fetch(token, user) }
        } }
        catch(e:MoodleException) {
            if (stamp == checks.stamp && owns(token) && user == owner && e.reason == MoodleException.Reason.AUTHENTICATION) fail(e)
            throw e
        }
        if (epoch != generation || user != owner || watches?.permits(id) != true || !checks.active(stamp) ||
            (kind != null && db.revision(id, kind, module) != revision)) throw CancellationException("Sessão alterada")
        result
    }
    suspend fun grades(id:Long): GradeReport = scoped(id, WatchKind.GRADE) { token,user -> api.grades(token,id,user) }
    suspend fun attempt(e:Entry):Attempt {
        val id=e.assignmentId ?:return Attempt()
        return scoped(requireNotNull(e.courseId)) { token,user -> api.attempt(token,id,user) }
    }
    private val ahead=PdfAhead(scope)
    fun preparePdf(e:Entry) {
        if(!connected || closing || e.pdf==null || e.kind !in setOf("resource","file") || e !in catalog.entries)return
        if((e.fileBytes?:0L)>PdfAhead.LIMIT)return
        if(io.app.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered)return
        ahead.start(e){ sink ->
            val shelf=documents?:return@start
            scoped(requireNotNull(e.courseId)) {token,_ ->
                shelf.copy(e,sink) { out ->api.downloadPreview(token,e.pdf,out,PdfAhead.LIMIT.toLong()) }
            }
        }
    }
    suspend fun content(e:Entry,sink:java.io.OutputStream) = withContext(io.main) {
        val acknowledge=loadContent(e,sink)
        acknowledge()
    }
    // The reader can acknowledge the transfer immediately. An export must wait
    // for the provider, not just the private staging file. Invoke on Main only.
    private suspend fun loadContent(e:Entry,sink:java.io.OutputStream):()->Unit = withContext(io.main) {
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
    private val copiesRoot get()=File(io.files,"saved-copies-v1")
    private var copyStore:SavedCopyStore?=null
    private var savedCopies by mutableStateOf(SavedCopies())
    var localCopy by mutableStateOf(false);private set

    fun refresh() { if (canRefresh) access?.let { connect(it,loginPending) } }
    private fun connect(token:String, fresh:Boolean) {
        val epoch=++generation
        active=true;syncing=true;refreshing=true;error=null
        access=token;loginPending=fresh;accepting=false
        checks.attach(this)
        val account = accountGeneration
        val stamp = checks.stamp
        val onDenied: () -> Unit = { checks.beginRejection(stamp) }
        worker=scope.launch {
            try {
                // Race the first identity read with the encrypted cache. Both constrain
                // this login, even if Cancel wins the race to stop the worker.
                val disk = index ?: withContext(Dispatchers.IO) { FastIndex(File(io.cache, "courses07"), token) }.also { index = it }
                fun inspect(actual: Long?, failure: Throwable?) {
                    if (stamp != checks.stamp || account != accountGeneration || access != token) throw CancellationException()
                    val rejected = (failure as? Exception)?.deniesAccess() == true
                    when (connectionDecision(epoch != generation, rejected, checks.owner, actual)) {
                        ConnectionDecision.REVOKE -> { rejectAccess(); throw CancellationException() }
                        ConnectionDecision.STOP -> {
                            if (actual != null) checks.identify(actual)
                            throw CancellationException()
                        }
                        ConnectionDecision.ACCEPT -> if (actual != null) check(checks.identify(actual))
                    }
                }
                val cache = async {
                    if (!fresh && owner == null) {
                        withContext(NonCancellable) {
                            val saved = withContext(cacheWorker) { io.cached(disk) }
                            inspect(saved?.owner, null)
                            saved
                        }
                    } else null
                }
                val request = async(Dispatchers.IO) {
                    val user = guardedEnrollment(io.main, { api.siteUser(token) }, onDenied) {
                        inspect(it.getOrNull(), it.exceptionOrNull())
                    }.getOrElse { return@async Result.failure<Enrollment>(it) }
                    cache.await()
                    ensureActive()
                    guardedEnrollment(io.main, { api.enrollment(token, user) }, onDenied) {
                        inspect(it.getOrNull()?.owner, it.exceptionOrNull())
                    }
                }
                val saved = cache.await()
                if (saved != null && epoch == generation) {
                    localCopy = true
                    adopt(saved, token, epoch, false)
                } else if (owner != null && (!preferencesReady || staleRule && !editingRules && ruleDrafts.edits.isEmpty())) {
                    loadPreferences(token, requireNotNull(owner), epoch)
                    if (epoch == generation && preferencesReady) showPeriod(selected, epoch)
                }
                val enrollment=request.await().getOrThrow()
                if(epoch!=generation)return@launch
                if (owner!=null && owner!=enrollment.owner) { logout();return@launch }
                val previous=roster
                accepting = true
                if(fresh) {
                    try { withContext(Dispatchers.IO) { io.saveToken(token) } }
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
        if(documents==null) documents=FileShelf(File(io.cache,"read07"),sessionKey(token,"files/${enrollment.owner}"))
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
        if (watches == null && old == null) loadPreferences(token, enrollment.owner, epoch)
        if (epoch != generation) return
        val enrolled = enrollment.courses.mapTo(hashSetOf()) { it.id }
        retireDrafts { it.course !in enrolled }
        ruleDrafts = ruleDrafts.enrolled(enrolled)
        if (editingCourse !in enrolled) { editingCourse = null; permissionRule = null }
        owner=enrollment.owner;terms=groups;roster=enrollment
        if(fresh)goCourses=true
        showPeriod(period,epoch)
    }
    private suspend fun loadPreferences(token: String, user: Long, epoch: Long) {
        val result = withContext(cacheWorker) {
            runCatching { val db = io.tracking(token, user); db to io.preferences(db) }.getOrNull()
        }
        if (epoch != generation) return
        if (result == null) {
            notice("Não foi possível ler os salvos e as preferências das disciplinas.")
            return
        }
        val (db, stored) = result
        watches = db; staleRule = false
        watchRules = stored.rules; favorites = stored.favorites
        receiveFeed(db, stored.feed)
        if (!runCatching { io.schedule(watchRules) }.getOrDefault(false))
            notice("Não foi possível agendar a verificação dos avisos.")
    }
    fun retryPreferences() {
        if (preferencesReady || !canRefresh) return
        val token = access ?: return
        val user = owner ?: return
        val epoch = ++generation
        syncing = true; refreshing = true
        worker = scope.launch {
            try {
                loadPreferences(token, user, epoch)
                if (epoch == generation && preferencesReady) {
                    showPeriod(selected, epoch)
                    refreshing = false
                    syncCourses(epoch, token)
                }
            } finally { if (epoch == generation) { syncing = false; refreshing = false } }
        }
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
        val rows = if (preferencesReady) visibleCourses(terms[period].orEmpty(),watchRules) else emptyList()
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
        val allowed = data.first.filterKeys { watches?.permits(it) == true }
        allRows += allowed; loaded = allowed.keys
        catalog = if (allowed.size == data.first.size) data.second else StudyCatalog(allowed.values.flatten())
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
            while (epoch == generation) {
                val snapshot = allRows
                val ids = names.keys.toList()
                val result = withContext(Dispatchers.Default) { StudyCatalog(ids.flatMap { snapshot[it].orEmpty() }) }
                if (epoch != generation) return
                if (snapshot !== allRows) continue // Another course changed, possibly a denial.
                catalog = result; loaded = ids.filterTo(mutableSetOf()) { it in snapshot }
                return
            }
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
            val db = watches ?: return
            val stamp = checks.stamp
            val (rows, topics) = withContext(contentWorker) {
                checks.fetch(io, stamp, token, db, id, WatchKind.MATERIAL) {
                    val all = api.materials(token, id)
                    val labels = all.mapIndexedNotNull { index, section ->
                        section.id?.let { sid -> "$id:$sid" to section.title.ifBlank { if (index == 0) "Geral" else "Seção ${section.number ?: index}" } }
                    }.toMap()
                    projectCourse(id, name, all) to labels
                }
            }
            if (generation != epoch || !db.permits(id)) return
            val disk=index
            val previous=allRows[id]
            if(previous==null || withContext(Dispatchers.Default){previous!=rows}) {
                if (generation != epoch || !db.permits(id)) return
                // A filtered listing is not a receipt or a denial. Invalidate the old
                // picker and any review; leave the local work bound to its exact target.
                drafts.forEach { (target, session) ->
                    if (target.course == id && rows.none { target.matches(it) }) session.suspendListing()
                }
                scope.launch(cacheWorker) { if (db.permits(id)) disk?.saveCourse(user,course,rows) }
                if(reading?.let {it.courseId==id && it !in rows && rows.none { parent -> parent.id==attachmentParent }}==true)closeSheet()
                allRows=allRows+(id to rows)
                publish(epoch)
            }
            if (epoch == generation && db.permits(id)) {
                sectionNames += id to topics
                knownFresh += id
                scanCourse(id)
            }
        } catch(e:CancellationException){throw e}
          catch(e:Exception){if(epoch==generation){
              failed=failed+id
              if(watchRules[id]?.follow?.isNotEmpty()==true) {
                  watchFailures=watchFailures+id;io.record(checks.stamp,false)
              }
          }}
        finally { if(epoch==generation) {fetching.remove(id);if(opening==id)opening=null} }
    }
    fun toggle(id: String, saved: Boolean) {
        val db = watches ?: return
        if (!connected || closing || id !in catalog.ids) return
        if (id.startsWith("summary:") && ":pos" in id) {
            notice("Esta seção não tem identificador estável. Salve o material desejado.")
            return
        }
        scope.launch {
            try {
                val result = withContext(cacheWorker) { db.setFavorite(id, saved) }
                if (db === watches) favorites = result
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
                    val file=File.createTempFile("usp-", ".part",io.cache)
                    try {
                        val pending=file.outputStream().use { sink -> loadContent(item,sink) }
                        val resolver=io.app.contentResolver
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
        ++accountGeneration;loginPending=false;accepting=false
        forumRead?.revoke(); forumRead = null
        retireDrafts { true }
        editingCourse=null;permissionRule=null;showingHidden=false;writingRule=false;ruleDrafts=RuleDrafts()
        ahead.clear();++generation;closing=true;worker?.cancel();foreground?.cancel();download?.cancel();closePortal();closeSheet()
        syncing=false;refreshing=false;terms=emptyMap();selected=null;access=null;owner=null;opening=null;goCourses=false;names=emptyMap();loaded=emptySet();failed=emptySet();fetching.clear()
        favorites=emptySet();allRows=emptyMap();catalog=StudyCatalog(emptyList());active=false;error=null;reset()
        copyStore=null;savedCopies=SavedCopies()
        watches=null;staleRule=false;updates=emptyList();watchRules=emptyMap();watchFailures=emptySet()
        scanning.values.toList().forEach {it.cancel()};scanning.clear();lastCheck.clear();checking=emptySet();notificationCourse=null
        val alertsStopped = checks.stop(io)
        val oldIndex=index;val oldFiles=documents
        index=null;documents=null;roster=null;knownFresh=emptySet();sectionNames=emptyMap();localCopy=false
        scope.launch {
            withContext(NonCancellable) {
                val filesRemoved = withContext(Dispatchers.IO) {
                    cleanAccountData(
                        { io.clearToken() },
                        { SavedCopyStore.clear(copiesRoot) },
                        { WatchStore.clearAll(File(io.files, "tracking08")) },
                        { oldIndex?.clear() }, { oldFiles?.clear() },
                        // Before adoption the account stores may not yet have a live handle.
                        { check(File(io.cache, "courses07").deleteRecursively()) },
                        { check(File(io.cache, "read07").deleteRecursively()) }
                    )
                }
                fun finish(cookiesCleared: Boolean) {
                    if (!alertsStopped || !filesRemoved || !cookiesCleared) {
                        error = "Não foi possível limpar a sessão por completo. Apague os dados do app em Ajustes do Android."
                        notice(requireNotNull(error))
                    }
                    closing = false
                }
                io.clearWeb(::finish)
            }
        }
    }
}