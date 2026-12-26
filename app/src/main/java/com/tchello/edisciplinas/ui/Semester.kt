package com.tchello.edisciplinas.ui

import androidx.compose.animation.core.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.rotate
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.SemiBold
import androidx.compose.ui.unit.dp
import com.tchello.edisciplinas.*
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

import com.tchello.edisciplinas.moodle.Course as Subject
import com.tchello.edisciplinas.auth.SITE
import androidx.compose.ui.text.style.TextOverflow

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun TermHeading(title:String, campus:Campus) {
    var open by remember { mutableStateOf(false) }
    val current=campus.selected
    Column(Modifier.fillMaxWidth()) {
        Header(title)
        if(current!=null) Row(Modifier.fillMaxWidth().padding(top=10.dp),verticalAlignment=Alignment.CenterVertically) {
            if (campus.terms.size < 2) Text(current.label, style = type.titleMedium, fontWeight = SemiBold)
            else FilledTonalButton({open=true},enabled=campus.locks.visibility) {
                Text(current.label,style=type.titleMedium,fontWeight=SemiBold)
                Icon(Icons.Rounded.KeyboardArrowDown,"Escolher semestre")
            }
            Spacer(Modifier.weight(1f))
            IconButton(campus::refresh,enabled=campus.canRefresh) {
                if(campus.syncing && campus.loaded.isNotEmpty()) CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp)
                else Icon(Icons.Rounded.Refresh,"Atualizar disciplinas")
            }
        }
        Coverage(campus)
    }
    if(open && campus.terms.size > 1) ModalBottomSheet(onDismissRequest={open=false},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        DialogBars()
        Text("Semestre",Modifier.padding(start=24.dp,bottom=12.dp).semantics { heading() },style=type.headlineSmall,fontWeight=SemiBold)
        LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false).selectableGroup(),contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=18.dp)) {
            campus.terms.entries.groupBy { it.key.year }.forEach { (year,periods) ->
                if(year!=0) item { Text(year.toString(),Modifier.padding(start=12.dp,top=16.dp,bottom=6.dp),color=c.primary,style=type.titleMedium,fontWeight=SemiBold) }
                items(periods,key={it.key.label}) { (term,rows) ->
                    val chosen=term==current
                    val ink=if(chosen)c.onPrimary else c.onSurface
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(if(chosen)c.primary else androidx.compose.ui.graphics.Color.Transparent)
                        .selectable(chosen,role=Role.RadioButton){ open=false;campus.switchPeriod(term) }
                        .heightIn(min=56.dp).padding(horizontal=14.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                        val label=if(term.half==0) "Sem semestre" else "${term.half}º semestre"
                        Text(label,Modifier.weight(1f).semantics { contentDescription=term.label },style=type.titleMedium,color=ink)
                        Text(if(rows.size==1) "1 turma" else "${rows.size} turmas",color=if(chosen) ink else c.onSurfaceVariant,style=type.bodyMedium)
                        if(chosen) Icon(Icons.Rounded.Check,null,Modifier.padding(start=12.dp),tint=ink)
                    }
                }
            }
        }
    }
}

@Composable internal fun SemesterCourses(m:StudyModel) {
    val campus=m.campus
    val groups=remember(campus.catalog) { campus.catalog.entries.groupBy { it.courseId } }
    val rows=campus.courses
    val repeated=remember(rows) { rows.groupingBy { it.badge() to it.displayTitle() }.eachCount() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cols=if(maxWidth>=360.dp && LocalDensity.current.fontScale<=1.12f && rows.size>1)2 else 1
        LazyColumn(Modifier.fillMaxSize(),contentPadding=pageSpace,verticalArrangement=Arrangement.spacedBy(10.dp)) {
            item { TermHeading("Disciplinas",campus); HiddenCourses(campus) }
            if(campus.preferencesReady && rows.isEmpty()) item { Text(if(campus.offerings.isEmpty()) "Nenhuma disciplina" else "Todas as disciplinas estão ocultas") }
            items(rows.chunked(cols),key={it.first().id}) { pair ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    pair.forEach { row ->
                        val entries=groups[row.id].orEmpty()
                        val code=row.badge();val name=row.displayTitle()
                        val label = if (repeated.getValue(code to name) > 1) {
                            listOfNotNull(row.code.ifBlank { code }.takeUnless { it.isBlank() || it == name },
                                row.id.toString()).joinToString(" · ")
                        } else code
                        val next=campus.catalog.nextFor(campus.names.getValue(row.id),m.now)
                        val bits=remember(entries) {
                            val tasks=entries.count { it.kind=="assign" }
                            val docs=entries.count { it.kind=="resource" || it.kind=="file" }
                            val topics=entries.map { it.sectionKey }.distinct().size
                            listOfNotNull(if(docs>0) if(docs==1) "1 arquivo" else "$docs arquivos" else null,
                                if(tasks>0) if(tasks==1) "1 tarefa" else "$tasks tarefas" else null,
                                if(entries.any { it.kind=="forum" }) "Fórum" else null).joinToString(" · ").ifEmpty {
                                when(topics){0->"Sem itens";1->"1 seção";else->"$topics seções"}
                            }
                        }
                        val highlighted=next!=null
                        val bg=when { highlighted->c.primaryContainer;entries.any { it.kind=="assign" }->c.tertiaryContainer
                            entries.any { it.preview!=null }->c.secondaryContainer;else -> c.surfaceContainerHigh }
                        val ink=when(bg) { c.primaryContainer->c.onPrimaryContainer;c.tertiaryContainer->c.onTertiaryContainer
                            c.secondaryContainer->c.onSecondaryContainer;else->c.onSurface }
                        val interactions=remember(row.id) { androidx.compose.foundation.interaction.MutableInteractionSource() }
                        val down by interactions.collectIsPressedAsState()
                        val corner by animateDpAsState(if(down)16.dp else 32.dp,spring(.6f,800f),label="Turma")
                        Surface({m.course=campus.names.getValue(row.id);campus.select(row.id)},
                            modifier=Modifier.weight(1f).fillMaxHeight(),shape=RoundedCornerShape(corner),color=bg,contentColor=ink,interactionSource=interactions) {
                            Column(Modifier.fillMaxWidth().heightIn(min=if(cols==2)174.dp else 124.dp).padding(18.dp)) {
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    if (label.isBlank() || label == name) Spacer(Modifier.weight(1f))
                                    else Text(label,Modifier.weight(1f),style=type.labelLarge,fontWeight=SemiBold)
                                    FollowButton(campus,row)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(name,style=type.titleLarge,fontWeight=SemiBold)
                                Spacer(Modifier.weight(1f));Spacer(Modifier.height(16.dp))
                                Text(when(row.id) {in campus.failed->if(row.id in campus.loaded) "Falha ao atualizar" else "Tentar novamente";in campus.loaded -> bits;else->"Carregando…"},style=type.bodyMedium)
                                if(next!=null)Text(next.whenLabel(m.now.atZone(uspZone).toLocalDate()).replace(" · "," · "),style=type.labelLarge,fontWeight=SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun SubjectPage(m:StudyModel,subject:Subject,entries:List<Entry>) {
    val campus=m.campus
    var tasksOnly by rememberSaveable(subject.id){mutableStateOf(false)}
    val tasks=remember(entries) { entries.filter { it.kind=="assign" }.sortedBy { it.date ?: Instant.MAX } }
    val sections=remember(entries) { entries.groupBy { it.sectionKey }.values.toList() }
    val labels=remember(sections) {
        val counts=sections.groupingBy { it.first().section }.eachCount()
        val seen=mutableMapOf<String,Int>()
        sections.mapIndexed { index,group ->
            val label=group.first().section
            val order=(seen[label] ?: 0)+1;seen[label]=order
            when {
                label.equals("Nova seção",true) -> "Seção ${index+1}"
                counts.getValue(label)>1 -> "$label · $order"
                else -> label
            }
        }
    }
    val compact=subject.format=="tiles" || sections.size>6 || entries.size>22
    // Store explicit decisions, not inversions of a default that changes at the compact threshold.
    var opened by rememberSaveable(subject.id) { mutableStateOf<List<String>>(emptyList()) }
    var closed by rememberSaveable(subject.id) { mutableStateOf<List<String>>(emptyList()) }
    fun expanded(id: String) = id in opened || id !in closed && (!compact || sections.size == 1)
    fun expand(id: String, show: Boolean) {
        opened = if (show) opened + id else opened - id
        closed = if (show) closed - id else closed + id
    }
    val listState=rememberLazyListState()
    androidx.activity.compose.BackHandler(tasksOnly && m.detail==null && campus.reading==null && campus.reportCourse==null && campus.portal==null) {
        tasksOnly=false
    }
    val anchor=m.courseAnchor
    LaunchedEffect(subject.id,anchor,sections) {
        if(anchor==null)return@LaunchedEffect
        val group=sections.indexOfFirst { rows -> rows.any {it.id==anchor} }
        if(group<0)return@LaunchedEffect
        val key=sections[group].first().sectionKey
        expand(key, true)
        tasksOnly=false
        // Header, then each preceding section header, its visible rows and spacer.
        val before=sections.take(group).sumOf { rows ->
            1 + if(expanded(rows.first().sectionKey)) rows.size+1 else 0
        }
        val offset=sections[group].indexOfFirst {it.id==anchor}
        withFrameNanos { }
        listState.scrollToItem(1+before+if(offset<2) 0 else offset+1)
        if(m.courseAnchor==anchor)m.courseAnchor=null
    }
    LaunchedEffect(subject.id,entries,opened,closed,tasksOnly) {
        if(!tasksOnly) {
            val candidates=entries.filter {it.pdf!=null}.associateBy {it.id}
            if(candidates.isNotEmpty()) snapshotFlow {
                listState.layoutInfo.visibleItemsInfo.firstNotNullOfOrNull {item->candidates[item.key as? String]}
            }.collectLatest {entry->if(entry!=null){delay(120);campus.preparePdf(entry)}}
        }
    }
    LazyColumn(Modifier.widthIn(max=700.dp).fillMaxSize(),state=listState,contentPadding=PaddingValues(start=18.dp,end=18.dp,top=8.dp,bottom=40.dp)) {
        item {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                IconButton({if(tasksOnly)tasksOnly=false else m.course=null}) {Icon(Icons.AutoMirrored.Rounded.ArrowBack,"Voltar")}
                val name = subject.displayTitle()
                val code = subject.badge().takeUnless { it.isBlank() || it == name }
                val fullName = listOfNotNull(code, name).joinToString(" · ")
                val id = subject.id.toString().takeIf { campus.names[subject.id] == "$fullName · $it" }
                Text(listOfNotNull(code, id, campus.selected?.label).joinToString(" · "),Modifier.weight(1f),style=type.titleMedium,color=c.primary)
                FollowButton(campus,subject)
            }
            Text(subject.displayTitle(),Modifier.padding(start=6.dp,top=10.dp,bottom=22.dp).semantics { heading() },style=type.headlineLarge,fontWeight=SemiBold)
            Row(Modifier.fillMaxWidth().padding(bottom=18.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                FilledTonalButton({campus.showGrades(subject.id)},Modifier.weight(1f).heightIn(min=52.dp),contentPadding=PaddingValues(8.dp)) {
                    Text("Notas")
                }
                if(tasks.isNotEmpty()) Button({tasksOnly=!tasksOnly},Modifier.weight(1f).heightIn(min=52.dp),contentPadding=PaddingValues(8.dp)) {
                    Text(if(tasksOnly) "Conteúdo" else "Tarefas")
                }
            }
            when {
                subject.id in campus.failed -> FilledTonalButton({campus.select(subject.id)}) {Text("Tentar novamente")}
                subject.id !in campus.loaded -> LinearProgressIndicator(Modifier.fillMaxWidth())
                sections.isEmpty() -> Text("Sem conteúdo")
            }
        }
        if(tasksOnly && tasks.isNotEmpty()) {
            items(tasks,key={it.id}) { entry -> StudyRow(entry,m,entry.date?.let {entry.whenLabel()} ?: entry.section,true) }
        } else sections.forEachIndexed { index,rows ->
            val first=rows.first();val key=first.sectionKey
            val show=expanded(key)
            val title=labels[index]
            item(key="section:$key") {
                val corner by animateDpAsState(if(show) 16.dp else 28.dp,spring(.6f,800f),label="Seção")
                val rotation by animateFloatAsState(if(show)180f else 0f,spring(.8f,380f),label="Indicador")
                val color by animateColorAsState(if(show)c.secondaryContainer else c.surfaceContainer,spring(1f,1600f),label="Fundo")
                Surface(onClick={expand(key, !show)},shape=RoundedCornerShape(corner),
                    color=color,contentColor=if(show)c.onSecondaryContainer else c.onSurface,modifier=Modifier.fillMaxWidth().padding(bottom=5.dp)) {
                    Row(Modifier.padding(horizontal=16.dp,vertical=17.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(title,Modifier.weight(1f).semantics { heading();stateDescription=if(show) "Expandida" else "Recolhida" },style=type.titleMedium,fontWeight=SemiBold)
                        Text(rows.size.toString(),style=type.labelLarge,color=if(show)c.onSecondaryContainer else c.onSurfaceVariant)
                        Icon(Icons.Rounded.KeyboardArrowDown,null,Modifier.rotate(rotation))
                    }
                }
            }
            if(show) {
                items(rows,key={it.id}) { e ->
                    if(e.kind=="summary" || e.kind=="label" && e.text.isNotBlank()) {
                        Column(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=12.dp)) {
                            Text(e.text,style=type.bodyLarge,maxLines=6,overflow=TextOverflow.Ellipsis)
                            TextButton({m.detail=e}) { Text("Ver texto completo") }
                        }
                    } else Box(Modifier.padding(start=(e.indent.coerceIn(0,2)*12).dp)) {
                        val format = when {
                            e.date != null -> e.whenLabel()
                            e.isPhoto() -> "Imagem"
                            e.pdf != null -> "PDF"
                            else -> kindName(e.kind.orEmpty())
                        }
                        val parent = e.text.takeIf { e.kind == "file" && !e.isPhoto() && it.isNotBlank() &&
                            it != e.title && it != e.section && it != format }
                        StudyRow(e, m, listOfNotNull(format, parent).joinToString(" · "))
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}

internal fun glyph(e:Entry):ImageVector = when {
    e.pdf!=null -> Icons.Rounded.PictureAsPdf
    e.isPhoto() -> Icons.Rounded.Image
    e.preview!=null -> Icons.Rounded.Description
    e.kind=="forum" -> Icons.Rounded.Forum
    e.kind=="folder" -> Icons.Rounded.Folder
    e.kind=="assign" -> Icons.AutoMirrored.Rounded.Assignment
    e.kind=="quiz" || e.kind=="questionnaire" -> Icons.Rounded.Quiz
    e.kind=="url" -> Icons.Rounded.Link
    e.kind=="book" -> Icons.AutoMirrored.Rounded.MenuBook
    e.date!=null -> Icons.Rounded.Event
    else -> Icons.AutoMirrored.Rounded.Article
}
