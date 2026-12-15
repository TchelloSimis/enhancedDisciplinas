package com.tchello.edisciplinas.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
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
                Button(campus::refresh) { Text("Tentar novamente") }
                TextButton(campus::logout) { Text("Esquecer sessão") }
            } else {
                Button(campus::signIn,Modifier.fillMaxWidth().heightIn(min=56.dp)) { Text("Entrar com a USP",style=type.titleMedium) }
                TextButton({m.local(true)}) { Text(if(m.imported!=null) "Abrir agenda local" else "Explorar sem entrar") }
            }
            TextButton({campus.web()}) { Text("Portal da USP") }
        }
    }
}

@Composable internal fun Account(m:StudyModel) {
    val campus = m.campus
    var menu by remember(campus.connected) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (campus.connected) "Conta USP" else "Modo local", Modifier.weight(1f), style = type.titleMedium)
            Box {
                IconButton({ menu = true }) {
                    Icon(Icons.Rounded.MoreVert, "Opções da conta")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (campus.connected) DropdownMenuItem(
                        text = { Text("Abrir portal") },
                        onClick = { menu = false; campus.web() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (campus.connected) "Sair neste aparelho" else "Limpar sessão local", color = c.error) },
                        onClick = { menu = false; m.local(false); campus.logout() }
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (campus.connected) {
            Coverage(campus)
            FilledTonalButton(campus::refresh, Modifier.fillMaxWidth(),
                enabled = !campus.syncing && campus.opening == null) {
                Text(if (campus.syncing) "Atualizando disciplinas…" else "Atualizar disciplinas")
            }
        } else {
            Button({ m.local(false); campus.signIn() }, Modifier.fillMaxWidth(), enabled = !m.busy) {
                Text("Entrar com a USP")
            }
        }
    }
}
@Composable internal fun Coverage(campus:Campus) {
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
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Button({campus.read(e)},Modifier.weight(1f).heightIn(min=56.dp)) {Text(if(e.pdf!=null) "Ler PDF" else if(e.isPhoto()) "Ver imagem" else "Abrir arquivo")}
            if(e.pdf!=null) FilledTonalButton(save,Modifier.heightIn(min=56.dp),enabled=!campus.saving) { Text(if(campus.saving) "Salvando…" else "Salvar PDF") }
            else FilledTonalIconButton(save,enabled=!campus.saving,modifier=Modifier.size(52.dp)) {
                Icon(androidx.compose.material.icons.Icons.Rounded.Download,if(e.isPhoto()) "Salvar imagem" else "Salvar arquivo")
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