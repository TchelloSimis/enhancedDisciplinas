package com.tchello.edisciplinas

import android.app.Application
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.tchello.edisciplinas.ui.CampusTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tchello.edisciplinas.moodle.MoodleClient
import com.tchello.edisciplinas.ui.StudyApp
import kotlinx.coroutines.*
import java.time.Instant
import suite.updates.Updates

class MainActivity : ComponentActivity() {
    private val model by viewModels<StudyModel>()
    override fun onResume() { super.onResume();model.campus.reloadNews() }
    override fun onNewIntent(intent:android.content.Intent) {super.onNewIntent(intent);receiveIntent(intent)}
    private fun receiveIntent(i:android.content.Intent) {
        if(i.action==OPEN_NEWS)model.campus.notificationCourse=i.getLongExtra("course",0).takeIf {it>0}
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val study=model // overlap Keystore and index reads with first composition
        if(state==null)receiveIntent(intent)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        setContent {
            CampusTheme(window) {
                Surface(color = MaterialTheme.colorScheme.surface) { StudyApp(study) }
            }
        }
    }
}

class StudyModel(app: Application) : AndroidViewModel(app) {
    init { Updates.start(app) }
    var settingsVisible = false
    internal var settingsSheet by mutableStateOf<com.tchello.edisciplinas.ui.Setting?>(null)
    private val prefs = app.getSharedPreferences("study", 0)
    private val calendar = LocalAgenda(app)
    var start by mutableStateOf(Start.from(prefs.getString("start", null))); private set
    val initialPage = start.page(prefs.getInt("last",0))
    fun rememberPage(page: Int) { if (page in 0..2) if (prefs.getInt("last",0) != page) prefs.edit().putInt("last",page).apply() }
    fun choose(value: Start) { start = value; prefs.edit().putString("start",value.name).apply() }
    var eventsFirst by mutableStateOf(prefs.getBoolean("eventsFirst",true)); private set
    fun prioritize(value: Boolean) { eventsFirst = value; prefs.edit().putBoolean("eventsFirst",value).apply() }
    var showMaterials by mutableStateOf(prefs.getBoolean("materials",true)); private set
    fun showMaterials(value: Boolean) { showMaterials = value; prefs.edit().putBoolean("materials",value).apply() }
    internal val campus=Campus(AndroidCampusIo(app),viewModelScope,{
        detail=null;course=null;query="";filter=Shelf.ALL;settingsSheet=null
    },{ message=it })
    val stars: Set<String> get() = if(campus.active) campus.favorites else localStars
    private var localStars by mutableStateOf(prefs.getStringSet("stars",emptySet()).orEmpty().toSet()); private set
    fun star(id: String, saved: Boolean) {
        if(campus.active) { campus.toggle(id, saved); return }
        localStars = if (saved) localStars + id else localStars - id
        prefs.edit().putStringSet("stars",stars).apply()
    }
    var now by mutableStateOf(Instant.now()); private set
    var imported by mutableStateOf<StudyCatalog?>(null); private set
    var busy by mutableStateOf(false); private set
    var failedLoad by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null)
    var status by mutableStateOf<String?>(null); private set
    var checking by mutableStateOf(false); private set
    private var currentDetail by mutableStateOf<Entry?>(null)
    var detail: Entry?
        get() = currentDetail
        set(value) {
            if (currentDetail?.id != value?.id) campus.releaseDetail(currentDetail)
            currentDetail = value
        }
    var courseAnchor by mutableStateOf<String?>(null)
    private var currentCourse by mutableStateOf<String?>(null)
    private var currentCourseId by mutableStateOf<Long?>(null)
    var course:String?
        get() = if (campus.active) campus.names[currentCourseId] else currentCourse
        set(value) {
            currentCourseId = if (campus.active && value != null) campus.names.entries.firstOrNull { it.value == value }?.key else null
            currentCourse = value.takeUnless { campus.active }
            courseAnchor=null
        }
    fun reconcileCourse() {
        if (campus.active && currentCourseId != null && currentCourseId !in campus.names) course = null
    }
    fun openInCourse(entry:Entry) {
        val id=entry.courseId ?: return
        val row=campus.catalog.entries.firstOrNull { it.courseId==id && it.id==entry.id } ?: return
        course=campus.names[id] ?: return
        courseAnchor=row.id
        campus.select(id)
        detail=row
    }
    var localMode by mutableStateOf(prefs.getBoolean("localMode",false)); private set
    fun local(value:Boolean) { localMode=value; prefs.edit().putBoolean("localMode",value).apply() }
    var query by mutableStateOf("")
    var filter by mutableStateOf(Shelf.ALL)
    fun tick() { val time=Instant.now();if(time.epochSecond/30!=now.epochSecond/30)now=time }
    var agendaStatus by mutableStateOf<String?>(null); private set
    var agendaError by mutableStateOf(false); private set
    init { campus.restore(); load() }
    fun pickerFailure() {
        agendaError = true
        agendaStatus = "Seletor indisponível. Ative um app de arquivos e tente novamente."
    }
    fun load() = update("Abrindo agenda…", "Não foi possível ler a agenda salva. Importe o .ics de novo.", null) { calendar.load() }
    fun importFile(uri: Uri) = update("Importando agenda…", "Não foi possível importar. Use um .ics de até 2 MB, sem recorrências.", "Agenda importada.") { calendar.replace(uri) }
    fun remove() = update("Apagando agenda…", "Não foi possível apagar a agenda.", "Agenda apagada. Exemplos restaurados.") { calendar.clear(); null }
    private fun update(progress: String, error: String, success: String?, operation: () -> List<Entry>?) {
        if (busy) return
        busy = true; agendaError = false; agendaStatus = progress
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { operation()?.let(::StudyCatalog) }
                if (imported != null || result != null) {
                    val keep = localStars.filterTo(mutableSetOf()) { id -> id.length != 64 || result?.ids?.contains(id) == true }
                    if (keep != localStars) { localStars = keep; prefs.edit().putStringSet("stars", keep).apply() }
                }
                imported = result
                failedLoad = false; agendaStatus = success
                if(!campus.active) { detail = null; course = null; query = ""; filter = Shelf.ALL }
            } catch (cancel: CancellationException) { throw cancel }
              catch (_: Exception) {
                if (imported == null && calendarExists()) failedLoad = true
                agendaError = true; agendaStatus = error
            } finally { busy = false }
        }
    }
    private fun calendarExists() = java.io.File(getApplication<Application>().noBackupFilesDir,"agenda-v1.json").exists()
    fun checkUsp() {
        if (checking) return
        checking = true
        status = null
        viewModelScope.launch {
            try {
                val config = withContext(Dispatchers.IO) { MoodleClient().publicConfig() }
                status = if (config.mobileEnabled) "${config.siteName} · Serviço móvel ativo." else "Serviço móvel desativado."
            } catch (cancel: CancellationException) { throw cancel }
              catch (_: Exception) { status = "Sem resposta válida da USP. Tente novamente." }
            finally { checking = false }
        }
    }
}
