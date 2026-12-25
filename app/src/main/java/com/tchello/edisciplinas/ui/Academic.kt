package com.tchello.edisciplinas.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tchello.edisciplinas.*
import com.tchello.edisciplinas.auth.*
import com.tchello.edisciplinas.moodle.*
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.time.format.DateTimeFormatter

@Composable internal fun StudySheets(m:StudyModel) {
    val campus=m.campus
    val course=campus.reportCourse
    val entry=campus.reading
    if(course==null && entry==null)return
    BackHandler { campus.closeSheet() }
    Surface(Modifier.fillMaxSize().then(if(campus.portal==null) Modifier else Modifier.clearAndSetSemantics { })) {
        if(course!=null) key(course) {
            val load:suspend ()->GradeReport=remember(course) { {campus.grades(course)} }
            GradesView(campus, campus.names.getValue(course),load,campus::closeSheet)
        } else if(entry!=null) key(entry.id) {
            val load:suspend (OutputStream)->Unit=remember(entry) { {sink-> campus.content(entry,sink)} }
            val save=saveAction(campus,entry)
            if(entry.pdf!=null) {
                PdfBook(entry,load,campus::closeSheet, save,campus.saving)
            } else if(entry.isPhoto()) ImageReader(entry,load,campus::closeSheet,onSave=save,saving=campus.saving)
            else SimpleFile(entry,load,campus::closeSheet,save,campus.saving)
        }
    }
}

@Composable internal fun saveAction(campus:Campus,entry:Entry):()->Unit {
    val campusContext=androidx.compose.ui.platform.LocalContext.current
    val ext=remember(entry.preview) {
        entry.preview?.let { runCatching { java.net.URI(it).path.substringAfterLast('.').lowercase() }.getOrNull() }
            ?.takeIf { it.matches(Regex("[a-z0-9]{1,8}")) } ?: "bin"
    }
    val mime=remember(ext) {android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri ->
        if(uri!=null)campus.saveCopy(entry,uri)
    }
    return {
        if(!campus.saving) {
            val stem=entry.title.replace(Regex("[^\\p{L}\\p{N} ._-]"),"_").trim().let {
                if(it.endsWith(".$ext",ignoreCase=true))it.dropLast(ext.length+1) else it
            }.trim('.',' ').take(96).ifEmpty { "Arquivo" }
            try {picker.launch("$stem.$ext")} catch(_:android.content.ActivityNotFoundException) {
                android.widget.Toast.makeText(campusContext,"Seletor de arquivos indisponível.",android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
}

private sealed interface Preview {
    data object Wait:Preview
    data object Failed:Preview
    class Lines(val rows:List<String>):Preview
}
private fun readBytes(data:ByteArray,type:PreviewType?):Preview {
    if(type==PreviewType.TEXT) {
        val text=data.decodeToString(throwOnInvalidSequence=true).removePrefix("\uFEFF")
        require('\u0000' !in text && !text.trimStart().startsWith("<!doctype html",true) && !text.trimStart().startsWith("<html",true))
        return Preview.Lines(text.lines().flatMap { if(it.length>4096) it.chunked(4096) else listOf(it) })
    }
    error("Unsupported text file")
}

@Composable private fun SimpleFile(entry:Entry,load:suspend(OutputStream)->Unit,close:()->Unit,save:()->Unit,saving:Boolean) {
    var retry by remember { mutableIntStateOf(0) }
    val view by produceState<Preview>(Preview.Wait,entry,retry) {
        value=Preview.Wait
        value=try {
            val sink=ByteArrayOutputStream();load(sink)
            withContext(Dispatchers.Default){readBytes(sink.toByteArray(),previewType(requireNotNull(entry.preview)))}
        } catch(cancel:CancellationException){ throw cancel }catch(_:Exception){Preview.Failed}
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(close){Icon(Icons.AutoMirrored.Rounded.ArrowBack,"Voltar")}
            Text(entry.title,Modifier.weight(1f).semantics { heading() },style=type.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
            IconButton(save,enabled=!saving && view is Preview.Lines){Icon(Icons.Rounded.Download,"Salvar arquivo")}
        }
        Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center) {
            when(val current=view) {
                Preview.Wait->CircularProgressIndicator()
                Preview.Failed->Column(horizontalAlignment=Alignment.CenterHorizontally) {
                    Text("Não foi possível ler o arquivo.", color = c.error)
                    Button({retry++}){Text("Tentar novamente")}
                }
                is Preview.Lines->SelectionContainer {
                    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(20.dp)) {
                        items(current.rows){Text(it,style=type.bodyLarge)}
                    }
                }
            }
        }
    }
}