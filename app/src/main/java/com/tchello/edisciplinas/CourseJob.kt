package com.tchello.edisciplinas

import android.app.*
import android.app.job.*
import android.content.*
import com.tchello.edisciplinas.auth.SessionStore
import com.tchello.edisciplinas.moodle.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

internal const val OPEN_NEWS="com.tchello.edisciplinas.OPEN_NEWS"
internal fun tracking(context:Context,token:String,owner:Long)=WatchStore(File(context.noBackupFilesDir,"tracking08"),token,owner)
internal fun courseClient(app:Application)=MoodleClient()
internal object Changes {
    private const val ID=8301
    const val PERIOD=15L*60*1000
    private const val DIAGNOSTICS="check09"
    fun diagnostics(context:Context)=context.getSharedPreferences(DIAGNOSTICS,Context.MODE_PRIVATE)
    fun scheduled(context:Context)=context.getSystemService(JobScheduler::class.java).getPendingJob(ID)?.intervalMillis==PERIOD
    fun record(context:Context,stamp:Long,ok:Boolean,background:Boolean) = synchronized(fence) {
        if(stamp==epoch) {
            val now=System.currentTimeMillis()
            val editor=diagnostics(context).edit().putLong(if(background)"background" else "foreground",now)
            if(ok) editor.putLong(if(background)"bgOk" else "fgOk",now)
            editor.apply()
        }
    }
    private const val CHANNEL="courses08"
    private val serial=Mutex()
    private val fence=Any()
    private val ruleEpochs = mutableMapOf<Long, Any>()
    @Volatile private var epoch=0L
    val stamp get()=epoch
    fun stop(context:Context) = synchronized(fence) {
        epoch++; ruleEpochs.clear()
        cleanAccountData(
            { diagnostics(context).edit().clear().apply() },
            { context.getSystemService(JobScheduler::class.java).cancel(ID) },
            { context.getSystemService(NotificationManager::class.java).cancelAll() }
        )
    }
    fun schedule(context:Context,rules:Map<Long,WatchRule>):Boolean {
        val scheduler=context.getSystemService(JobScheduler::class.java)
        if(rules.values.none { !it.hidden && it.notify.isNotEmpty() }) {scheduler.cancel(ID);return true}
        if(scheduled(context))return true
        return runCatching {scheduler.schedule(JobInfo.Builder(ID,ComponentName(context,CourseJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
            .setPeriodic(PERIOD,5L*60*1000).build())==JobScheduler.RESULT_SUCCESS}.getOrDefault(false)
    }
    fun ruleChanged(context: Context, id: Long) = synchronized(fence) {
        ruleEpochs[id] = Any() // Invalidate this offering only, even across a quick hide/show.
        cancelCourse(context, id)
    }
    fun cancelCourse(context:Context,id:Long) {context.getSystemService(NotificationManager::class.java).cancel("updates:$id",ID)}
    fun enabled(context:Context):Boolean {
        val manager=context.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
    }
    private fun post(context:Context,id:Long,items:List<News>):Boolean {
        val amount=items.size
        if(amount==0 || !enabled(context))return false
        val manager=context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"Novidades das disciplinas",NotificationManager.IMPORTANCE_DEFAULT))
        val intent=Intent(context,MainActivity::class.java).setAction(OPEN_NEWS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("course",id).setIdentifier("updates:$id")
        val open=PendingIntent.getActivity(context,ID,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val fileCount=items.count {it.fileUpdated}
        val headline=when {
            fileCount==0 -> context.getString(R.string.app_name)
            amount==1 -> "Arquivo atualizado"
            fileCount==amount -> "$fileCount arquivos atualizados"
            else -> "$amount novidades na sua turma"
        }
        val body=when {
            fileCount==0 -> if(amount==1) "Uma novidade na sua turma" else "$amount novidades na sua turma"
            amount==1 -> items.first().title
            fileCount==amount -> items.take(3).joinToString(" · ") {it.title}
            fileCount==1 -> "Um arquivo atualizado"
            else -> "$fileCount arquivos atualizados"
        }
        val redacted=Notification.Builder(context,CHANNEL).setSmallIcon(R.drawable.ic_updates)
            .setContentTitle(context.getString(R.string.app_name)).setContentText("Há novidades nas suas disciplinas").build()
        val n=Notification.Builder(context,CHANNEL).setSmallIcon(R.drawable.ic_updates)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(redacted)
            .setContentTitle(headline).setContentText(body.take(300))
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(false).build()
        manager.notify("updates:$id",ID,n)
        return true
    }
    // The same scanner serves explicit refreshes and the Android job. Never seed from an
    // unavailable source, and never post on behalf of a previous login or disabled rule.
    suspend fun scan(context:Context,api:MoodleClient,token:String,owner:Long,db:WatchStore,
                     id:Long,entries:List<Entry>?,background:Boolean,stamp:Long):Boolean=serial.withLock {
        if(stamp!=epoch)return@withLock false
        val revision = synchronized(fence) { ruleEpochs[id] }
        fun current() = synchronized(fence) { stamp == epoch && ruleEpochs[id] === revision }
        val rule=db.rules()[id]?:return@withLock true
        if(rule.hidden)return@withLock true
        val kinds=if(background)rule.notify else rule.follow
        if(kinds.isEmpty())return@withLock true
        var valid=true
        val rows=if(kinds.any { it!=WatchKind.GRADE }) entries ?: try {
            runInterruptible { projectCourse(id,"",api.materials(token,id)) }
        } catch(e:CancellationException){throw e} catch(e:Exception){valid=false;null} else null

        for(kind in kinds) {
            currentCoroutineContext().ensureActive()
            if (!current()) return@withLock false
            val signals=try { runInterruptible {
                when(kind) {
                    WatchKind.GRADE->gradeSignals(api.grades(token,id,owner))
                    WatchKind.FORUM->api.discussionSignals(token,id,requireNotNull(rows))
                    else->entrySignals(requireNotNull(rows),kind,rule)
                }
            }} catch(e:CancellationException){throw e} catch(_:Exception){valid=false;continue}
            currentCoroutineContext().ensureActive()
            if (!current()) return@withLock false
            db.observe(id,kind,signals,rule)
        }
        // Pending alerts are persisted in the same atomic write as the observed revision.
        // A failed dispatch must not disappear just because the next scan is unchanged.
        if(rule.notify.isNotEmpty()) {
            val pending=db.pending(id)
            if(pending.isNotEmpty() && db.rules()[id]==rule && SessionStore(context).read()==token) {
                val accepted=synchronized(fence) {
                    current() && runCatching { post(context,id,pending) }.getOrDefault(false)
                }
                if(accepted) {
                    db.acknowledge(pending.mapTo(hashSetOf()){it.id})
                    synchronized(fence) { if(stamp==epoch)diagnostics(context).edit().putLong("posted",System.currentTimeMillis()).apply() }
                    if(db.rules()[id]!=rule)cancelCourse(context,id)
                } else valid=false
            }
        }
        valid
    }
}
class CourseJob:JobService() {
    private var job:Job?=null
    override fun onStartJob(params:JobParameters):Boolean {
        val stamp=Changes.stamp
        job=CoroutineScope(Dispatchers.IO).launch {
            var complete=false
            try {
                val token=SessionStore(application).read()?:return@launch
                val api=courseClient(application)
                val enrollment=runInterruptible {api.enrollment(token)}
                if(stamp!=Changes.stamp || SessionStore(application).read()!=token)return@launch
                val db=tracking(application,token,enrollment.owner)
                val allowed=enrollment.courses.mapTo(hashSetOf()){it.id}
                var ok=true
                for((id,rule) in db.rules()) {
                    ensureActive()
                    if(stamp!=Changes.stamp)return@launch
                    if(id in allowed && !rule.hidden && rule.notify.isNotEmpty())
                        try { if(!Changes.scan(application,api,token,enrollment.owner,db,id,null,true,stamp))ok=false }
                        catch(e:CancellationException){throw e}catch(_:Exception){ok=false}
                }
                complete=ok
            } catch(e:CancellationException){throw e} catch(_:Exception){ /* retry only on the next regular window */ }
            finally { if(isActive) withContext(Dispatchers.Main.immediate) {
                Changes.record(application,stamp,complete,true)
                jobFinished(params,false)
            } }
        }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean { job?.cancel();job=null;return false }
    override fun onDestroy() { job?.cancel();super.onDestroy() }
}