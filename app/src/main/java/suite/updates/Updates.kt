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
    data class Info(val auto: Boolean, val title: String, val status: String, val url: String?, val busy: Boolean)
    fun info(c: Context): Info {
        val p = prefs(c)
        val installed = runCatching { c.packageManager.getPackageInfo(c.packageName,0).versionName }.getOrNull().orEmpty()
        val tag = p.getString("tag",null).orEmpty()
        val url = if (Release.newer(tag,installed)) Release.link(tag) else null
        val title = label("Atualizações", "Updates") + " · " + installed
        val auto = p.getBoolean("auto",true)
        val state = when {
            busy -> label("Consultando…", "Checking…")
            p.getLong("until",0) - now() in 1..86400 -> label("Limite de consultas. Tente mais tarde.","Rate limited. Try later.")
            else -> when (p.getString("state",null)) {
                "FOUND" -> if (url != null) label("$tag disponível", "$tag available") else label("Versão instalada em dia", "Up to date")
                "EMPTY" -> label("Sem versão estável publicada", "No stable release yet")
                "MISSING" -> label("Versão estável indisponível", "Stable release unavailable")
                "ERROR", "LIMIT" -> if (Release.PRIVATE) label("Não foi possível consultar. Confira o Tailscale.", "Could not check. Check Tailscale.") else label("Não foi possível consultar o GitHub.","Could not reach GitHub.")
                else -> label("Nenhuma consulta concluída", "Not checked yet")
            }
        }
        return Info(auto,title,state,url,busy)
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
                    edit.putString("state",r.status.name).putLong("checked",System.currentTimeMillis()/1000)
                    when (r.status) {
                        Release.Status.FOUND -> edit.putString("tag",r.tag)
                        Release.Status.EMPTY, Release.Status.MISSING -> edit.remove("tag")
                        else -> Unit
                    }
                }
                edit.apply()
                publish()
            }
        },"app-release").start()
    }
}