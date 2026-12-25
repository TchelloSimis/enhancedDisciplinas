package com.tchello.edisciplinas

import android.app.*
import android.app.job.*
import android.content.*
import com.tchello.edisciplinas.auth.SessionStore
import com.tchello.edisciplinas.moodle.*
import kotlinx.coroutines.*
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.os.SystemClock

internal const val OPEN_NEWS="com.tchello.edisciplinas.OPEN_NEWS"
internal class AndroidCampusIo(override val app: Application) : CampusIo {
    private val session = SessionStore(app)
    override val api = MoodleClient()
    override val checks get() = Changes.checks
    override val main get() = Dispatchers.Main.immediate
    override val cache get() = app.cacheDir
    override val files get() = app.noBackupFilesDir
    override fun elapsed() = SystemClock.elapsedRealtime()
    override fun readToken() = session.read()
    override fun saveToken(token: String) = session.save(token)
    override fun clearToken() = session.clear()
    override fun clearWeb(done: (Boolean) -> Unit) {
        val cleared = cleanAccountData({ WebStorage.getInstance().deleteAllData() })
        try {
            val cookies = CookieManager.getInstance()
            cookies.removeAllCookies {
                done(cleanAccountData({ cookies.flush(); check(!cookies.hasCookies()) }) && cleared)
            }
        } catch (_: Exception) { done(false) }
    }
    override fun schedule(rules: Map<Long, WatchRule>) = Changes.schedule(app, rules)
    override fun allowed() = Changes.enabled(app)
    override fun stop() = Changes.stop(app)
    override fun cancel(id: Long) = Changes.cancelCourse(app, id)
    override fun post(id: Long, items: List<News>) = Changes.post(app, id, items)
    override fun record(stamp: Long, ok: Boolean) = Changes.record(app, stamp, ok, false)
    override fun posted(stamp: Long) {
        Changes.diagnostics(app).edit().putLong("posted", System.currentTimeMillis()).apply()
    }
}
internal object Changes {
    private const val ID=8301
    const val PERIOD=15L*60*1000
    private const val DIAGNOSTICS="check09"
    fun diagnostics(context:Context)=context.getSharedPreferences(DIAGNOSTICS,Context.MODE_PRIVATE)
    fun scheduled(context:Context)=context.getSystemService(JobScheduler::class.java).getPendingJob(ID)?.intervalMillis==PERIOD
    fun record(context:Context,stamp:Long,ok:Boolean,background:Boolean) = synchronized(checks.fence) {
        if(stamp==checks.stamp) {
            val now=System.currentTimeMillis()
            val editor=diagnostics(context).edit().putLong(if(background)"background" else "foreground",now)
            if(ok) editor.putLong(if(background)"bgOk" else "fgOk",now)
            editor.apply()
        }
    }
    private const val CHANNEL="courses08"
    val checks = CourseChecks()
    fun stop(context:Context) = synchronized(checks.fence) {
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
    fun cancelCourse(context:Context,id:Long) {context.getSystemService(NotificationManager::class.java).cancel("updates:$id",ID)}
    fun enabled(context:Context):Boolean {
        val manager=context.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
    }
    fun post(context:Context,id:Long,items:List<News>):Boolean {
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
}
class CourseJob:JobService() {
    private var job:Job?=null
    override fun onStartJob(params:JobParameters):Boolean {
        val io = AndroidCampusIo(application)
        val stamp = io.checks.stamp
        job=CoroutineScope(Dispatchers.IO).launch {
            var complete=false
            try {
                complete = io.checks.background(io, stamp)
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
