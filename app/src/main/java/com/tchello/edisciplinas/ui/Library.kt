package com.tchello.edisciplinas.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.SemiBold
import androidx.compose.ui.unit.dp
import com.tchello.edisciplinas.*
import java.time.*
import kotlinx.coroutines.*

@Composable internal fun Courses(m: StudyModel, catalog: StudyCatalog, demo: Boolean, go: (Int) -> Unit) {
    if(m.campus.active) { SemesterCourses(m);return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pageSpace) {
        item { Header("Disciplinas",demo,open = { go(3) }); Spacer(Modifier.height(22.dp)) }
        items(catalog.courses, key = { it }) { course ->
            val next = remember(catalog,course,m.now) { catalog.nextFor(course,m.now) }
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { m.course = course }
                .heightIn(min = 56.dp).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(course, style = type.titleMedium, fontWeight = SemiBold)
                    next?.let {
                        Text(it.whenLabel(m.now.atZone(uspZone).toLocalDate()), style = type.bodyMedium, color = c.onSurfaceVariant)
                    }
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight,null,tint = c.onSurfaceVariant)
            }
        }
    }
}

@Composable internal fun Course(m: StudyModel, entries: List<Entry>, name: String) {
    val campus=m.campus
    if(campus.active) {
        val row=campus.courses.firstOrNull { campus.names[it.id]==name } ?:return
        SubjectPage(m,row,entries);return
    }
    val sections = remember(entries) { entries.groupBy { it.section } }
    LazyColumn(Modifier.widthIn(max = 700.dp).fillMaxSize(),contentPadding = pageSpace) {
        item { Header(name, back = { m.course = null }) }
        sections.forEach { (section, contents) ->
            item { Subhead(section) }
            items(contents) { entry -> StudyRow(entry, m, if (entry.date != null) entry.whenLabel() else entry.kind?.let(::kindName).orEmpty()) }
        }
    }
}

private val options = listOf(Shelf.ALL, Shelf.SAVED)

/** Only one search field. The header stays put between shelves and follows
 * the viewport when leaving the library in either direction. */
@Composable internal fun LibraryHeading(m:StudyModel, demo:Boolean, go:(Int)->Unit, navigation:StudyPager, modifier:Modifier) {
    val keyboardUp=WindowInsets.ime.getBottom(LocalDensity.current)>0
    val short=LocalConfiguration.current.screenHeightDp<540 || keyboardUp || LocalDensity.current.fontScale>1.15f
    Column(modifier.background(c.surface).padding(horizontal=20.dp)) {
        if(!short) {
            Spacer(Modifier.height(24.dp))
            if(m.campus.active) TermHeading("Biblioteca",m.campus) else Header("Biblioteca",demo,open={go(3)})
        }
        Spacer(Modifier.height(10.dp))
        TextField(value=m.query,onValueChange={m.query=it.take(150)},singleLine=true,
            modifier=Modifier.fillMaxWidth(),shape=CircleShape,placeholder={Text("Buscar")},
            leadingIcon={Icon(Icons.Rounded.Search,null)},trailingIcon={
                if(m.query.isNotEmpty())IconButton({m.query=""}){Icon(Icons.Rounded.Close,"Limpar busca")}
            },colors=TextFieldDefaults.colors(unfocusedIndicatorColor=androidx.compose.ui.graphics.Color.Transparent,
                focusedIndicatorColor=androidx.compose.ui.graphics.Color.Transparent,unfocusedContainerColor=c.surfaceContainerHigh))
        Spacer(Modifier.height(8.dp));LibraryTabs(options,navigation);Spacer(Modifier.height(8.dp))
    }
}

@Composable internal fun Library(m: StudyModel, catalog: StudyCatalog, savedOnly:Boolean) {
    val query=m.query.trim()
    val keyboardUp=WindowInsets.ime.getBottom(LocalDensity.current)>0
    val short=LocalConfiguration.current.screenHeightDp<540 || LocalDensity.current.fontScale>1.15f
    if (m.campus.active && !m.campus.preferencesReady) {
        if (short || keyboardUp) LazyColumn(Modifier.fillMaxSize(), contentPadding = pageSpace) {
            item { Coverage(m.campus) }
        }
        return
    }
    val saved=if(savedOnly)m.stars else null
    val groups by produceState<List<CourseGroup>?>(null,catalog,query,saved) {
        value=withContext(Dispatchers.Default) { groupLibrary(catalog.search(query,saved){ensureActive()}) }
    }
    val scroll=rememberLazyListState()
    var previous by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(query) }
    LaunchedEffect(query) { if(previous!=query){scroll.scrollToItem(0);previous=query} }
    var folded by androidx.compose.runtime.saveable.rememberSaveable(query) {mutableStateOf(arrayListOf<String>())}
    LazyColumn(Modifier.fillMaxSize(),state=scroll,contentPadding=PaddingValues(start=20.dp,end=20.dp,bottom=pageBottomDp.dp)) {
        if(short && m.campus.active && !keyboardUp) item {TermHeading("Biblioteca",m.campus)}
        if(groups==null) item {LinearProgressIndicator(Modifier.fillMaxWidth())}
        if(groups?.isEmpty()==true && !m.campus.syncing) item {
            Text(when {
                query.isNotEmpty() -> "Nenhum resultado"
                savedOnly -> "Nenhum item salvo"
                else -> "Nenhum item"
            },Modifier.padding(top=20.dp),style=type.bodyLarge,color=c.onSurfaceVariant)
        }
        groups.orEmpty().forEach { group ->
            val show=group.key !in folded
            item(key="header:${group.key}",contentType="course") {
                Surface(onClick={folded=ArrayList(folded).apply {if(!remove(group.key)) add(group.key)}},
                    modifier=Modifier.fillMaxWidth().padding(top=8.dp,bottom=4.dp),shape=groupShape,
                    color=if(show)c.secondaryContainer else c.surfaceContainerHigh) {
                    Row(Modifier.heightIn(min=56.dp).padding(horizontal=16.dp,vertical=12.dp),
                        horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(group.name,Modifier.weight(1f).semantics{heading();stateDescription=if(show) "Expandida" else "Recolhida"},
                            style=type.titleMedium,fontWeight=SemiBold)
                        Text(group.entries.size.toString(),style=type.labelLarge)
                        Icon(if(show)Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,null)
                    }
                }
            }
            if(show)items(group.entries,key={it.id},contentType={"entry"}) { e ->
                StudyRow(e,m,if(e.date==null)e.section else e.whenLabel())
            }
        }
    }
}

// TchelloSTT SwipePages: scrollable text tabs, one full-width elastic indicator.
@Composable private fun LibraryTabs(options:List<Shelf>,navigation:StudyPager) {
    val pager = navigation.pager
    val scroll=rememberScrollState()
    val widths=remember(options){mutableStateMapOf<Int,Int>()}
    val bg=c.secondaryContainer;val selected=c.onSecondaryContainer;val off=c.onSurfaceVariant
    val active=(navigation.confirmed-2).coerceIn(0,1)
    val highlighted=(pager.currentPage-2).coerceIn(0,1)
    LaunchedEffect(active,widths.size,scroll.maxValue) {
        if(widths.size==options.size && scroll.maxValue>0 && scroll.maxValue<Int.MAX_VALUE) {
            val center=(0 until active).sumOf { widths[it]?:0 }+(widths[active]?:0)/2
            scroll.animateScrollTo((center-scroll.viewportSize/2).coerceIn(0,scroll.maxValue))
        }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).selectableGroup().drawBehind {
        if(widths.size==options.size) {
            val position=(pager.currentPage-2+pager.currentPageOffsetFraction).coerceIn(0f,options.lastIndex.toFloat())
            val i=position.toInt();val j=(i+1).coerceAtMost(options.lastIndex)
            val angle=(position-i)*Math.PI/2
            val origin=(0 until i).sumOf {widths[it]?:0}.toFloat()
            val w=widths[i]!!.toFloat();val next=widths[j]!!.toFloat()
            val left=origin+w*(1f-kotlin.math.cos(angle).toFloat());val right=origin+w+next*kotlin.math.sin(angle).toFloat()
            val inset=4.dp.toPx();val radius=(size.height-2*inset)/2
            // drawBehind uses physical coordinates, while Row places from logical start.
            val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - right else left
            drawRoundRect(bg,androidx.compose.ui.geometry.Offset(x,inset),androidx.compose.ui.geometry.Size(right-left,2*radius),androidx.compose.ui.geometry.CornerRadius(radius))
        }
    }) {
        options.forEachIndexed {i,option ->
            Box(Modifier.onSizeChanged {widths[i]=it.width}.clip(CircleShape).selectable(i==active,role=Role.Tab,onClick={
                navigation.move(2+i)
            }).heightIn(min=48.dp).padding(horizontal=20.dp,vertical=8.dp),contentAlignment=Alignment.Center) {
                Text(option.label,style=type.labelLarge,fontWeight=SemiBold,maxLines=1,color=if(i==highlighted && widths.size==options.size)selected else off)
            }
        }
    }
}

@Composable internal fun Reader(m: StudyModel, e: Entry, demo: Boolean) {
    if(m.campus.connected && e.kind=="forum") {
        Forums(m.campus,e) {m.detail=null};return
    }
    if(e.pdf!=null)LaunchedEffect(e.id,e.modified,e.fileRevision,e.preview) {m.campus.preparePdf(e)}
    val saved = e.id in m.stars
    val backDispatcher=androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    Column(Modifier.widthIn(max = 700.dp).fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ if(backDispatcher!=null)backDispatcher.onBackPressed() else m.detail=null }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack,"Voltar") }
            val section = if (demo) "Exemplo" else e.section.takeUnless { it == e.title || it == e.course }
            if (section.isNullOrBlank()) Spacer(Modifier.weight(1f))
            else Text(section, Modifier.weight(1f), style = type.labelLarge, color = c.onSurfaceVariant)
            IconToggleButton(saved, { m.star(e.id, it) }, enabled = !m.campus.active || m.campus.preferencesReady) { Icon(if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,if (saved) "Remover dos salvos" else "Salvar") }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp,vertical = 20.dp)) {
            val repeatedCaption = e.kind == "file" && e.text == e.title
            if (repeatedCaption) androidx.compose.foundation.text.selection.SelectionContainer {
                Text(e.title, style = type.headlineLarge, fontWeight = SemiBold)
            } else Text(e.title, style = type.headlineLarge, fontWeight = SemiBold)
            Text(e.course, Modifier.padding(top = 12.dp), style = type.titleMedium, color = c.primary)
            if (demo) Text(e.section, style = type.bodyMedium, color = c.onSurfaceVariant)
            val copyLabel=m.campus.savedCopyLabel(e)
            if(copyLabel!=null) CopyStatus(copyLabel)
            val newVersion = copyLabel == null && e.id in m.campus.updatedFiles
            if (e.preview!=null && (e.fileBytes!=null || newVersion)) {
                Row(Modifier.padding(top=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    if(newVersion) Text("Nova versão",style=type.labelLarge,color=c.primary,fontWeight=SemiBold)
                    val context=androidx.compose.ui.platform.LocalContext.current
                    e.fileBytes?.let { Text(android.text.format.Formatter.formatShortFileSize(context,it),style=type.bodyMedium,color=c.onSurfaceVariant) }
                }
            }
            if (e.date != null) Text(e.whenLabel() + if (e.allDay) " · Dia inteiro" else " · Brasília",
                modifier = Modifier.padding(top = 16.dp, bottom = 12.dp), style = type.titleMedium)
            if(m.campus.active && (e.preview!=null || e.kind=="assign")) MaterialActions(m,e)
            if(e.kind=="assign" && e.text.isNotBlank())Subhead("Enunciado")
            if (e.text.isNotBlank() && !repeatedCaption) androidx.compose.foundation.text.selection.SelectionContainer {
                Text(e.text, Modifier.padding(top = 28.dp),style = type.bodyLarge)
            }
            if(m.campus.active && e.preview==null && e.kind!="assign") MaterialActions(m,e)
            else if (!m.campus.active && !demo) WebButton(m,"Abrir calendário da USP","calendar/view.php")
        }
    }
}
