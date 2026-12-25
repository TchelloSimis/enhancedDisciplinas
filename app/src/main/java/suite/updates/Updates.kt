package suite.updates

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast

internal fun label(pt: String, en: String) = if (Release.EN) en else pt

/** All admission, preference changes and listeners are confined to the UI thread. */
internal object Updates {
    private val observers = mutableSetOf<() -> Unit>()
    private var busy = false
    private var epoch = 0L
    private fun prefs(c: Context) = c.getSharedPreferences("app-updates", Context.MODE_PRIVATE)
    private fun now() = System.currentTimeMillis()/1000
    fun watch(callback: () -> Unit): () -> Unit {
        observers.add(callback)
        callback()
        return { observers.remove(callback) }
    }
    private fun publish() = observers.toList().forEach { it() }
    fun start(context: Context) = check(context,false)
    fun enter(context: Context) = check(context,false)
    fun auto(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("auto",on).apply()
        if (!on) epoch++
        publish()
        if (on) check(c,true)
    }
    data class Info(val auto: Boolean, val installed: String, val display: ReleaseDisplay) {
        val url get() = display.url
    }
    fun info(c: Context): Info {
        val p = prefs(c)
        val installed = runCatching { c.packageManager.getPackageInfo(c.packageName,0).versionName }.getOrNull().orEmpty()
        val tag = p.getString("tag",null).orEmpty()
        val state = p.getString("state", null)
        val found = p.getLong("found", if (state == "FOUND") p.getLong("checked", 0) else 0)
        return Info(p.getBoolean("auto", true), installed, releaseDisplay(installed, tag, state,
            found, p.getLong("until", 0), now(), busy))
    }
    fun open(c: Context) {
        val url = info(c).url ?: return
        try { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)) }
        catch (_: Exception) { Toast.makeText(c, label("Não foi possível abrir o GitHub.","Could not open GitHub."),Toast.LENGTH_SHORT).show() }
    }
    fun check(c: Context, manual: Boolean) {
        val app = c.applicationContext
        val p = prefs(app)
        val now = now()
        if (!Release.allow(p.getBoolean("auto",true),manual,busy,p.getLong("until",0),now)) return
        if (!manual && now - p.getLong("checked",0) in 0..29) return
        val id = epoch
        busy = true
        publish()
        Thread({
            val r = try { Release.fetch() } catch (_: Exception) { Release.Result(Release.Status.ERROR) }
            Handler(Looper.getMainLooper()).post {
                busy = false
                val edit = p.edit().putLong("until",if (r.wait>0) System.currentTimeMillis()/1000 + r.wait else 0L)
                if (id == epoch) {
                    if (p.getString("state", null) == "FOUND" && !p.contains("found"))
                        edit.putLong("found", p.getLong("checked", 0))
                    edit.putString("state",r.status.name).putLong("checked",System.currentTimeMillis()/1000)
                    when (r.status) {
                        Release.Status.FOUND -> edit.putString("tag",r.tag).putLong("found", System.currentTimeMillis()/1000)
                        Release.Status.EMPTY, Release.Status.MISSING -> edit.remove("tag").remove("found")
                        else -> Unit
                    }
                }
                edit.apply()
                publish()
            }
        },"app-release").start()
    }
}