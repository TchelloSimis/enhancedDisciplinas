package com.tchello.edisciplinas.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.font.FontWeight.Companion.SemiBold
import androidx.compose.ui.unit.dp
import com.tchello.edisciplinas.*

@Composable internal fun TodayTiles(catalog:StudyCatalog,loading:Boolean,open:(Shelf)->Unit) {
    val types=listOf(Shelf.FILES,Shelf.TASKS,Shelf.FORUMS)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top=18.dp)) {
        val compact=maxWidth.value / androidx.compose.ui.platform.LocalDensity.current.fontScale < 330
        val tiles=types.filter { !catalog.library.ready(it).isNullOrEmpty() }
        if(loading || tiles.isEmpty())return@BoxWithConstraints
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            tiles.chunked(if(compact)2 else 3).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    row.forEach { shelf ->
                        val count=catalog.library.ready(shelf).orEmpty().size
                        Surface(onClick={open(shelf)},modifier=Modifier.weight(1f).fillMaxHeight(),
                            shape=RoundedCornerShape(24.dp),color=when(shelf){
                                Shelf.FILES->c.primaryContainer
                                Shelf.TASKS->c.tertiaryContainer
                                else->c.secondaryContainer
                            }) {
                            Column(Modifier.padding(horizontal=14.dp,vertical=12.dp)) {
                                Text(count.toString(),style=type.headlineMedium,fontWeight=Bold)
                                Text(shelf.label,style=type.titleSmall,fontWeight=SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ContentsSheet(model:StudyModel,catalog:StudyCatalog,shelf:Shelf,close:()->Unit) {
    val groups=remember(catalog,shelf){groupLibrary(catalog.library.ready(shelf).orEmpty())}
    ModalBottomSheet(onDismissRequest=close,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        DialogBars()
        Row(Modifier.fillMaxWidth().padding(start=24.dp,end=12.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(shelf.label,Modifier.weight(1f).semantics{heading()},style=type.headlineSmall,fontWeight=SemiBold)
            IconButton(close){Icon(Icons.Rounded.Close,"Fechar")}
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false),contentPadding=PaddingValues(start=12.dp,end=12.dp,bottom=24.dp)) {
            groups.forEach { group ->
                item(key="course:${group.key}") {
                    Text(group.name,Modifier.padding(horizontal=12.dp,vertical=12.dp).semantics{heading()},
                        color=c.primary,style=type.titleMedium,fontWeight=SemiBold)
                }
                items(group.entries,key={it.id}) { entry ->
                    Surface(onClick={close();model.openInCourse(entry)},shape=MaterialTheme.shapes.large,
                        color=c.surfaceContainerLow,modifier=Modifier.fillMaxWidth().padding(vertical=2.dp)) {
                        Row(Modifier.padding(14.dp),horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {
                            Icon(glyph(entry),null,tint=c.primary)
                            Column(Modifier.weight(1f)) {
                                Text(entry.title,style=type.titleMedium,fontWeight=SemiBold)
                                val context=if(entry.date!=null)entry.whenLabel() else entry.section
                                if(context.isNotBlank() && context!=entry.title)Text(context,style=type.bodyMedium,color=c.onSurfaceVariant)
                                model.campus.savedCopyLabel(entry)?.let {CopyStatus(it)}
                            }
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight,null)
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun CopyStatus(label:String) {
    Text(label,Modifier.padding(vertical=3.dp),style=type.labelLarge,color=c.primary,fontWeight=SemiBold)
}
