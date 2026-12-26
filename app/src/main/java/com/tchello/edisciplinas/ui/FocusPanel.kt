package com.tchello.edisciplinas.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tchello.edisciplinas.*

@Composable internal fun TopicRow(title:String,on:Boolean,click:()->Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on,role=Role.Checkbox){click()}.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
        Checkbox(on,null,Modifier.padding(horizontal=12.dp))
        Text(title,Modifier.weight(1f).padding(vertical=6.dp),style=type.bodyLarge,fontWeight=if(on)FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable internal fun TodayMaterials(m:StudyModel,catalog:StudyCatalog) {
    val campus=m.campus
    val rules=remember(campus.watchRules,campus.names){campus.watchRules.filterKeys {it in campus.names}}
    val focused=rules.any { WatchKind.MATERIAL in it.value.follow && !it.value.hidden }
    val subjects=remember(catalog){catalog.entries.asSequence().filter {it.isReading()}.mapNotNull {it.courseId}.toSet()}
    var picked by rememberSaveable(campus.selected?.label){mutableStateOf<Long?>(null)}
    val course=picked?.takeIf {it==0L || it in subjects}
    val labels = campus.courseOptions
    val rows=remember(catalog,m.stars,rules,course,campus.updates){
        val recent=campus.updates.asSequence().filterNot {it.read}.mapNotNull {it.entryId}.toHashSet()
        focusMaterials(catalog.entries,m.stars,rules,course,unread=recent)
    }
    if(subjects.isEmpty() && !focused)return
    Column(Modifier.fillMaxWidth().padding(top=20.dp)) {
        Text("Materiais",style=type.titleLarge,fontWeight=FontWeight.Bold)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val limit = maxWidth
            LazyRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (focused) item { FilterChip(course == null, { picked = null }, { Text("Acompanhados") }) }
                item { FilterChip(course == 0L || (!focused && course == null), { picked = if (focused) 0L else null }, { Text("Todos") }) }
                items(campus.courses.filter { it.id in subjects }, key = { it.id }) { row ->
                    FilterChip(course == row.id, { picked = row.id }, { Text(labels.getValue(row.id)) },
                        modifier = Modifier.widthIn(max = limit).heightIn(min = 48.dp))
                }
            }
        }
        if(rows.isEmpty()) Text("Sem outros materiais",style=type.bodyMedium,color=c.onSurfaceVariant)
        rows.forEach { e -> key(e.id) {
            val subject = labels[e.courseId] ?: e.course
            val section = e.section.takeUnless { it.isBlank() || it == subject || it == e.title }
            StudyRow(e, m, listOfNotNull(subject, section).joinToString(" · "))
        } }
    }
}