package com.tchello.edisciplinas.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tchello.edisciplinas.*
import com.tchello.edisciplinas.R
import com.tchello.edisciplinas.auth.SITE
import com.tchello.edisciplinas.moodle.openPage
import com.tchello.edisciplinas.moodle.PageContents
import kotlinx.coroutines.CancellationException

@Composable internal fun Welcome(m:StudyModel) {
    val campus=m.campus
    var forget by remember { mutableStateOf(false) }
    if (forget) ExitConfirmation(m) { forget = false }
    Box(Modifier.fillMaxSize(), contentAlignment=Alignment.Center) {
        Column(Modifier.widthIn(max=460.dp).verticalScroll(rememberScrollState()).padding(28.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Surface(shape=CircleShape, color=androidx.compose.ui.res.colorResource(R.color.launcher_background)) {
                Image(painterResource(R.drawable.initial_cap),null,Modifier.size(108.dp).wrapContentSize(unbounded=true).requiredSize(162.dp))
            }
            Text(androidx.compose.ui.res.stringResource(R.string.app_name), style=type.headlineLarge,fontWeight=FontWeight.SemiBold)
            Text("Aplicativo não oficial",style=type.bodyMedium,color=c.onSurfaceVariant)
            Spacer(Modifier.height(18.dp))
            campus.error?.let { Text(it,color=c.error,style=type.bodyMedium) }
            if(campus.active) {
                Button(campus::refresh, enabled = campus.canRefresh) { Text("Tentar novamente") }
                TextButton({ forget = true }) { Text("Esquecer sessão") }
            } else {
                Button(campus::signIn,Modifier.fillMaxWidth().heightIn(min=56.dp)) { Text("Entrar com a USP",style=type.titleMedium) }
                TextButton({m.local(true)}) { Text(if(m.imported!=null) "Abrir agenda local" else "Explorar sem entrar") }
            }
            TextButton({campus.web()}) { Text("Portal da USP") }
        }
    }
}

@Composable internal fun ExitConfirmation(m: StudyModel, dismiss: () -> Unit) {
    CampusAlert(onDismissRequest = dismiss, title = { Text("Esquecer a sessão neste aparelho?") },
        text = { Text("O app remove o acesso salvo, os cookies, os dados da conta, os salvos e os avisos. " +
            "A agenda local e os arquivos exportados ficam onde estão. A sessão na USP não é revogada.",
            Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton({
            if (!m.campus.closing && !m.campus.saving && !m.campus.writingRule) {
                dismiss(); m.local(false); m.campus.logout()
            }
        }, enabled = !m.campus.closing && !m.campus.saving && !m.campus.writingRule) { Text("Esquecer sessão", color = c.error) } },
        dismissButton = { TextButton(dismiss) { Text("Cancelar") } })
}

@Composable internal fun Coverage(campus:Campus) {
    if (campus.connected && !campus.preferencesReady) {
        Text("Não foi possível ler os salvos e as preferências. Recarregue para ver as disciplinas.",
            style = type.bodyMedium, color = c.error)
        TextButton(campus::retryPreferences, enabled = campus.canRefresh) { Text("Recarregar preferências") }
    }
    if(!campus.syncing && !campus.localCopy && campus.failed.isEmpty() && campus.error==null)return
    Column(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        if(campus.syncing && campus.loaded.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if(campus.localCopy && !campus.syncing) Text("Dados da última atualização",style=type.bodyMedium,color=c.onSurfaceVariant)
        if(campus.failed.isNotEmpty()) Text("Não foi possível atualizar algumas disciplinas.",style=type.bodyMedium,color=c.error)
        campus.error?.let { Text(it,color=c.error,style=type.bodyMedium) }
    }
}
internal fun kindName(kind:String)=when(kind){
    "assign"->"Tarefa";"forum"->"Fórum";"quiz"->"Questionário";"resource"->"Arquivo";"folder"->"Pasta"
    "file"->"Arquivo";"summary"->"Informações";"questionnaire"->"Enquete";"choice"->"Escolha";"lesson"->"Lição";"page"->"Página";"url"->"Link";"book"->"Livro";"label"->"Texto";else->"Atividade"
}
@Composable internal fun MaterialActions(m:StudyModel,e:Entry) {
    val campus=m.campus
    val id=e.courseId ?:return
    val link=e.link ?: "$SITE/course/view.php?id=$id"
    Spacer(Modifier.height(20.dp))
    if(e.kind=="assign") {
        NativeSubmission(campus,e){m.detail=null}
        TextButton({campus.showGrades(id)}) {Text("Notas da disciplina")}
    } else if(e.preview!=null) {
        val save=saveAction(campus,e)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stack = e.pdf != null && maxWidth.value < 288 * androidx.compose.ui.platform.LocalDensity.current.fontScale
            val read: @Composable (Modifier) -> Unit = { modifier ->
                Button({ campus.read(e) }, modifier.heightIn(min = 56.dp)) {
                    Text(if (e.pdf != null) "Ler PDF" else if (e.isPhoto()) "Ver imagem" else "Abrir arquivo")
                }
            }
            val export: @Composable (Modifier) -> Unit = { modifier ->
                if (e.pdf != null) FilledTonalButton(save, modifier.heightIn(min = 56.dp), enabled = !campus.saving) {
                    Text(if (campus.saving) "Salvando…" else "Salvar PDF")
                } else FilledTonalIconButton(save, enabled = !campus.saving, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Rounded.Download, if (e.isPhoto()) "Salvar imagem" else "Salvar arquivo")
                }
            }
            if (stack) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                read(Modifier.fillMaxWidth()); export(Modifier.fillMaxWidth())
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                read(Modifier.weight(1f)); export(Modifier)
            }
        }
    } else if(e.kind=="page" && e.moduleId!=null) {
        var retry by remember { mutableIntStateOf(0) }
        val body by produceState<PageContents?>(null,e.id,retry) {
            value=null
            value=try {campus.scoped(id){token,_->campus.api.openPage(token,id,e.moduleId)}}
                catch(cancel:CancellationException){throw cancel}catch(_:Exception){PageContents("",emptyList())}
        }
        when(val page=body) {
            null->LinearProgressIndicator(Modifier.fillMaxWidth())
            else->{
                if(page.body.isNotBlank())androidx.compose.foundation.text.selection.SelectionContainer { Text(page.body,style=type.bodyLarge) }
                if(page.body.isBlank() && page.files.isEmpty()) {
                    Text("Não foi possível ler a página.");TextButton({retry++}){Text("Tentar novamente")}
                }
                for(file in page.files) FilledTonalButton({campus.readAttachment(e,file.address,file.title)},Modifier.padding(top=8.dp).heightIn(min=48.dp)) {Text(file.title)}
            }
        }
    } else if(e.kind in setOf("folder","resource","url","file")) {
        val children=remember(campus.catalog,e.id) {campus.catalog.entries.filter {
            it.courseId==id && it.kind=="file" && it.preview!=null && it.id.startsWith(e.id+":")
        }}
        for(child in children) {
            FilledTonalButton({campus.read(child)},Modifier.fillMaxWidth()) { Text(child.title) }
            campus.savedCopyLabel(child)?.let { CopyStatus(it) }
        }
        if(e.kind!="folder" || children.isEmpty()) TextButton({campus.web(link)}) {Text("Abrir atividade no portal")}
    } else if(e.kind !in setOf("summary","label")) {
        FilledTonalButton({campus.web(link)},Modifier.fillMaxWidth().heightIn(min=52.dp)) {Text("Abrir atividade no portal")}
    }
}