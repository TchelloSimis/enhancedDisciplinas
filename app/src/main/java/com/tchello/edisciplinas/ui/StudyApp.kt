package com.tchello.edisciplinas.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.math.roundToInt
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.SemiBold
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.dp
import com.tchello.edisciplinas.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import androidx.lifecycle.repeatOnLifecycle
import suite.updates.Updates

internal val c @Composable get() = MaterialTheme.colorScheme
internal val type @Composable get() = MaterialTheme.typography
internal val groupShape = RoundedCornerShape(20.dp)
internal val pageSpace = PaddingValues(start = 20.dp, end = 20.dp, top = 24.dp, bottom = pageBottomDp.dp)

@Composable fun StudyApp(model: StudyModel) {
    val pager = rememberPagerState(initialPage = model.initialPage) { 5 }
    val navigation = rememberStudyPager(pager)
    val snack = remember { SnackbarHostState() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val today = model.now.atZone(uspZone).toLocalDate()
    val campus = model.campus
    val demo = model.localMode && !campus.restoring && !campus.active && model.imported == null && !model.failedLoad
    val catalog = if (campus.active) campus.catalog else model.imported ?: remember(today, demo, model.busy) { StudyCatalog(if (demo && !model.busy) examples(today) else emptyList()) }
    val ime = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var trail by rememberSaveable(campus.connected,model.localMode) { mutableStateOf(arrayListOf(navigation.confirmed)) }
    var headerPx by remember { mutableIntStateOf(0) }
    val headerVisible by remember(pager) { derivedStateOf {
        val p=pager.currentPage+pager.currentPageOffsetFraction
        p>1f && p<4f
    } }
    val tapTab: (Int) -> Unit = { tab ->
        val target = dockTarget(tab, navigation.confirmed, model.filter == Shelf.SAVED)
        navigation.move(target, fromDock = true)
    }
    val go: (Int) -> Unit = { tab ->
        navigation.move(dockTarget(tab, navigation.confirmed, model.filter == Shelf.SAVED))
    }
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while(isActive) {
                model.tick()
                if(model.detail==null && campus.notificationCourse==null)campus.checkNow()
                delay(15_000)
            }
        }
    }
    LaunchedEffect(navigation.confirmed,campus.connected,model.localMode,campus.selected) {
        val page=navigation.confirmed
        trail=ArrayList(visitPage(trail,page))
        model.rememberPage(dockIndex(page))
        if (page in 2..3) model.filter=if(page==3)Shelf.SAVED else Shelf.ALL
        else { focus.clearFocus(); keyboard?.hide() }
    }
    LaunchedEffect(model.message) { model.message?.let { snack.showSnackbar(it); model.message = null } }
    LaunchedEffect(campus.goCourses) {
        if (campus.goCourses) { model.local(false); navigation.jump(1);campus.goCourses=false }
    }
    val detail = model.detail?.let { old ->
        if(!campus.active) old else remember(catalog,old) { catalog.entries.firstOrNull { it.id==old.id } }
    }
    LaunchedEffect(catalog) {
        if(campus.active && model.detail!=null && model.detail?.id !in catalog.ids) model.detail=null
    }
    LaunchedEffect(campus.names) { model.reconcileCourse() }
    val course = model.course
    val main=(campus.connected || (model.localMode && !campus.active)) && !campus.closing && !campus.restoring
    val searching=navigation.confirmed in 2..3 && model.query.isNotEmpty()
    BackHandler(main && detail==null && course==null && campus.portal==null && campus.reading==null &&
        campus.reportCourse==null && (searching || trail.size>1 || pager.isScrollInProgress)) {
        if (pager.isScrollInProgress) navigation.cancel()
        else if(searching) { focus.clearFocus();keyboard?.hide(); model.query = "" }
        else if(trail.size>1) navigation.move(trail[trail.lastIndex-1])
    }
    BackHandler(detail != null || course != null) {
        if (model.detail != null) model.detail = null else model.course = null
    }
    LaunchedEffect(campus.notificationCourse,campus.connected,campus.refreshing,campus.saving,course,detail,campus.portal,
        campus.reading,campus.reportCourse,campus.editingRules,model.settingsSheet) {
        val id=campus.notificationCourse?:return@LaunchedEffect
        // Never discard a draft, dismiss an open document or take over a sign-in.
        if(!campus.connected || campus.refreshing || campus.saving || campus.editingRules || model.settingsSheet!=null || course!=null || detail!=null ||
            campus.portal!=null || campus.reading!=null || campus.reportCourse!=null)return@LaunchedEffect
        campus.notificationCourse=null
        val term=campus.terms.entries.firstOrNull {(_,rows)->rows.any {it.id==id}}?.key?:return@LaunchedEffect
        if(!campus.preferencesReady || campus.watchRules[id]?.hidden==true)return@LaunchedEffect
        if(campus.selected!=term)campus.switchPeriod(term) else campus.refresh()
        campus.reloadNews();navigation.jump(0)
    }
    val obscured=campus.reportCourse!=null || campus.reading!=null || campus.portal!=null
    val context = LocalContext.current
    val settingsVisible = main && navigation.confirmed == 4 && course == null && detail == null
    LaunchedEffect(settingsVisible) {
        if (settingsVisible && !model.settingsVisible) Updates.enter(context)
        model.settingsVisible = settingsVisible
    }
    BackHandler(campus.cancellable, campus::cancelConnection)
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().then(if(obscured) Modifier.clearAndSetSemantics { } else Modifier)) {
        val wide = useStudyRail(maxWidth.value, maxHeight.value)
        if (campus.restoring || campus.closing || (campus.active && !campus.connected && campus.syncing)) {
            Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                if(campus.cancellable) TextButton(campus::cancelConnection) { Text("Cancelar") }
            }
        } else if (!campus.connected && (campus.active || !model.localMode)) {
            Welcome(model)
        } else Row(if (course != null || detail != null) Modifier.fillMaxSize().clearAndSetSemantics { } else Modifier.fillMaxSize()) {
            if (wide && detail == null && course == null) {
                FamilyDock(navigation, tapTab, Modifier.align(Alignment.CenterVertically).padding(horizontal = 12.dp), rail = true)
            }
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                HorizontalPager(pager, Modifier.fillMaxSize(), pageSpacing = 12.dp,
                    flingBehavior=PagerDefaults.flingBehavior(pager,snapPositionalThreshold=.30f,snapAnimationSpec=pageSpring),
                    userScrollEnabled = detail == null && course == null) { page ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Box(Modifier.widthIn(max = 700.dp).fillMaxSize()) {
                            if (!campus.active && model.busy && page != 4) CircularProgressIndicator(Modifier.align(Alignment.Center))
                            else key(campus.selected) { when (page) {
                                0 -> Today(model, catalog, today, demo, go)
                                1 -> Courses(model, catalog, demo, go)
                                2,3 -> Box(Modifier.fillMaxSize().padding(top=with(LocalDensity.current){headerPx.toDp()})) {
                                    Library(model,catalog,savedOnly=page==3)
                                }
                                4 -> Settings(model)
                            } }
                        }
                    }
                }
                if(headerVisible) {
                    val spacing=with(LocalDensity.current){12.dp.toPx()}
                    LibraryHeading(model,demo,go,navigation,Modifier.offset {
                        val p=pager.currentPage+pager.currentPageOffsetFraction
                        val shift=p.coerceIn(2f,3f)-p
                        IntOffset((shift*(pager.layoutInfo.pageSize+spacing)).roundToInt(),0)
                    }.widthIn(max=700.dp).fillMaxWidth().onSizeChanged {headerPx=it.height})
                }
                if (!wide && !ime && course == null && detail == null)
                    FamilyDock(navigation, tapTab, Modifier.align(Alignment.BottomCenter).padding(bottom = dockBottomDp.dp))
            }
        }
        // Keep the originating list composed so Back restores the exact reading position.
        if (course != null || detail != null) {
            Surface(Modifier.fillMaxSize(), color = c.surface) {
                Box(contentAlignment = Alignment.TopCenter) {
                    if (course != null) Box(if(detail==null) Modifier else Modifier.clearAndSetSemantics { }) {
                        Course(model, catalog.byCourse[course].orEmpty(), course)
                    }
                    if (detail != null) Surface(Modifier.fillMaxSize()) { key(detail.id) { Reader(model, detail, demo) } }
                }
            }
        }
    }
    StudySheets(model)
    if (campus.connected) {
        campus.editingCourse?.let { id -> key(id) { FollowEditor(campus, id) } }
        if (campus.showingHidden) HiddenEditor(campus)
    }
    if(campus.portal==null) Box(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.BottomCenter) {
        SnackbarHost(snack,Modifier.padding(bottom=if(obscured)24.dp else (dockThicknessDp + dockBottomDp + 8).dp))
    }
    campus.portal?.let { target -> key(target) { Surface(Modifier.fillMaxSize()) { PortalView(campus,target) } } }
}

@Composable internal fun Header(title: String, demo: Boolean = false, back: (() -> Unit)? = null, open: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Voltar") }
        Text(title, Modifier.weight(1f).semantics { heading() }, style = type.headlineLarge, fontWeight = SemiBold)
        if (demo && open != null) TextButton(open) { Text("Exemplo") }
    }
}

@Composable internal fun Subhead(text: String) {
    Text(text, Modifier.padding(top = 26.dp, bottom = 12.dp).semantics { heading() }, style = type.titleLarge, fontWeight = SemiBold)
}

private val shortDate = DateTimeFormatter.ofPattern("EEE, d MMM",pt)
private val fullDate = DateTimeFormatter.ofPattern("d MMM yyyy",pt)
private val clock = DateTimeFormatter.ofPattern("HH:mm",pt)
internal fun Entry.whenLabel(today: LocalDate? = null): String {
    val time = date?.atZone(uspZone) ?: return section
    val day = when(time.toLocalDate()) {
        today -> "Hoje"
        today?.plusDays(1) -> "Amanhã"
        else -> time.format(if (time.year == today?.year) shortDate else fullDate)
    }
    return if (allDay) day else "$day · ${time.format(clock)}"
}

@Composable internal fun StudyRow(e: Entry, model: StudyModel, supporting: String, grouped: Boolean = false) {
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().clip(if (grouped) RoundedCornerShape(4.dp) else RoundedCornerShape(16.dp))
        .clickable { focus.clearFocus(); if(e.isPhoto() && model.campus.active) model.campus.read(e) else model.detail = e }.padding(vertical = 14.dp, horizontal = if (grouped) 16.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        val saved = e.id in model.stars
        val highlighted=saved || e.kind=="assign"
        Box(Modifier.size(44.dp).background(if(highlighted)c.tertiaryContainer else c.secondaryContainer,
            if(highlighted) CircleShape else RoundedCornerShape(16.dp)),contentAlignment=Alignment.Center) {
            Icon(if (saved) Icons.Rounded.Bookmark else glyph(e),
                if (saved) "Salvo" else null, tint = if(highlighted)c.onTertiaryContainer else c.onSecondaryContainer, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val copyLabel=model.campus.savedCopyLabel(e)
            if(copyLabel!=null) CopyStatus(copyLabel)
            else if (e.id in model.campus.updatedFiles) Text("Nova versão",style=type.labelMedium,color=c.primary,fontWeight=SemiBold)
            Text(e.title, style = type.titleMedium, fontWeight = SemiBold)
            if (supporting.isNotBlank() && supporting != e.title) Text(supporting, style = type.bodyMedium, color = c.onSurfaceVariant)
        }
        if(e.preview!=null && model.campus.active) IconButton({model.campus.read(e)}) {
            if(e.isPhoto()) Icon(Icons.Rounded.ZoomIn,"Ver imagem: ${e.title} · ${e.course}",tint=c.primary)
            else Icon(Icons.AutoMirrored.Rounded.MenuBook,"Ler ${e.title} · ${e.course}",tint=c.primary)
        }
    }
}

@Composable private fun Today(m: StudyModel, catalog: StudyCatalog, today: LocalDate, demo: Boolean, go: (Int) -> Unit) {
    val home = remember(catalog,m.now,m.stars,m.eventsFirst) { catalog.home(m.now,m.stars,m.eventsFirst) }
    var contents by remember(m.campus.selected) { mutableStateOf<Shelf?>(null) }
    contents?.let { shelf -> ContentsSheet(m,catalog,shelf) {contents=null} }
    val upcoming = home.upcoming
    val saved = home.saved

    fun LazyListScope.agenda() {
        if (upcoming.isEmpty()) {
            if (!m.campus.syncing && !home.hasDates) item {
                Text(when {
                    !m.campus.active && m.failedLoad -> "Agenda indisponível"
                    m.campus.localCopy || m.campus.failed.isNotEmpty() -> "Nenhum prazo próximo nos dados disponíveis"
                    m.campus.active -> "Nenhum prazo próximo"
                    else -> "Nenhum evento próximo"
                }, Modifier.padding(top = 16.dp), color = if (!m.campus.active && m.failedLoad) c.error else c.onSurfaceVariant)
            }
            return
        }
        item { Subhead("Próximas datas") }
        upcoming.firstOrNull()?.let { first ->
            item {
                Surface(onClick = { m.detail = first }, shape = RoundedCornerShape(28.dp), color = c.primaryContainer, contentColor = c.onPrimaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(22.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                val time=first.date?.atZone(uspZone)
                                Text(first.whenLabel(today).substringBefore(" · "),style=type.titleMedium,fontWeight=SemiBold)
                                if(time!=null && !first.allDay) Text(time.format(clock),style=type.displayLarge.copy(fontFeatureSettings="tnum"),fontWeight=Bold)
                            }
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight,null)
                        }
                        Spacer(Modifier.height(20.dp))
                        Text(first.title, style = type.headlineSmall, fontWeight = SemiBold)
                        Text(first.course, Modifier.padding(top = 4.dp), style = type.bodyLarge)
                    }
                }
            }
        }
        if (upcoming.size > 1) items(upcoming.size - 1, key = { upcoming[it+1].id }) { i ->
            val event = upcoming[i+1]
            StudyRow(event,m,"${event.course} · ${event.whenLabel(today)}")
        }
    }
    fun LazyListScope.bookmarks() {
        if (saved.isNotEmpty()) {
            item { Subhead("Salvos") }
            items(saved, key = { "saved:${it.id}" }) { StudyRow(it,m,if (it.date == null) it.course else "${it.course} · ${it.whenLabel(today)}") }
        }
        if(m.showMaterials && m.campus.connected) item { TodayMaterials(m,catalog) }
        else if(m.showMaterials && home.materials.isNotEmpty()) {
            item { Subhead("Materiais") }
            items(home.materials, key = { "reading:${it.id}" }) { StudyRow(it,m,it.course) }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pageSpace) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(today.dayOfMonth.toString(), style = type.displayLarge.copy(fontFeatureSettings = "tnum"), color = c.primary, fontWeight = Bold)
                Column(Modifier.weight(1f)) {
                    Text(today.format(DateTimeFormatter.ofPattern("EEEE",pt)).replaceFirstChar { it.uppercase() }, style = type.titleMedium, fontWeight = SemiBold)
                    Text(today.format(DateTimeFormatter.ofPattern("MMMM yyyy",pt)), style = type.bodyMedium, color = c.onSurfaceVariant)
                }
                if(m.campus.active) TextButton({go(1)}) { Text(m.campus.selected?.label ?: "Disciplinas") }
                else TextButton({ go(3) }) { Text(if (demo) "Exemplo" else "Agenda") }
            }
        }
        if (m.campus.active) item("coverage") { Coverage(m.campus) }
        if (!m.campus.active || m.campus.preferencesReady) {
            if (m.eventsFirst) agenda()
            if (m.campus.active) {
                item("news") { Updates(m,go) }
                item { TodayTiles(catalog,m.campus.syncing && m.campus.loaded.isEmpty()) {contents=it} }
            }
            bookmarks()
            if (!m.eventsFirst) agenda()
        }
    }
}
