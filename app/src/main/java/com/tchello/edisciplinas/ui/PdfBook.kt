package com.tchello.edisciplinas.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.tchello.edisciplinas.Entry
import com.tchello.edisciplinas.moodle.MoodleException
import java.io.OutputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.*

private val memorySaver=listSaver<PaperMemory,Any>(save={ m ->
    val p=m.place;listOf(p.index,p.fraction,p.scale,p.horizontal)
},restore={PaperMemory(PaperPlace(it[0] as Int,it[1] as Float,it[2] as Float,it[3] as Float))})

@Composable internal fun PdfBook(entry:Entry,load:suspend (OutputStream)->Unit,onClose:()->Unit,
                                 onSave:()->Unit,saving:Boolean) {
    val context=LocalContext.current.applicationContext
    val gap=with(LocalDensity.current){8.dp.toPx()}
    key(entry.id,entry.modified,entry.fileRevision){
        val memory=rememberSaveable(saver=memorySaver){PaperMemory()}
        var attempt by remember {mutableIntStateOf(0)}
        var failure by remember(attempt){mutableStateOf<String?>(null)}
        var received by remember(attempt){mutableLongStateOf(0L)}
        var session by remember(attempt){mutableStateOf<PaperSession?>(null)}
        LaunchedEffect(attempt){
            try {
                withContext(Dispatchers.IO){
                    readPdf(context.cacheDir,load,{ received=it }) { pdf,text,destinations ->
                        withContext(Dispatchers.Main.immediate){
                            coroutineScope {
                                val live=PaperSession(pdf,text,destinations,this,gap,memory)
                                session=live
                                try { live.serve() } finally {session=null}
                            }
                        }
                    }
                }
            } catch (cancel: CancellationException) {
                currentCoroutineContext().ensureActive()
                failure = "O carregamento foi interrompido."
            } catch (_: PdfTooLarge) {
                failure = "O PDF excede o limite de 512 MiB."
            } catch (e: MoodleException) {
                failure = if(e.reason==MoodleException.Reason.LIMIT) "PDF acima de 512 MiB." else e.reason.description
            } catch (_: SecurityException) {
                failure = "Este PDF pode exigir uma senha."
            } catch (error: Exception) {
                failure = when {
                    generateSequence<Throwable>(error) { it.cause }.take(8).any {
                        it is android.system.ErrnoException && it.errno == android.system.OsConstants.ENOSPC
                    } -> "Espaço insuficiente. Libere espaço e tente novamente."
                    received > 0 -> "PDF incompleto ou inválido."
                    else -> "Não foi possível abrir o PDF."
                }
            } catch (_: OutOfMemoryError) {
                failure = "Memória insuficiente para abrir o PDF."
            }
        }
        val book=session
        BackHandler {
            when {
                book==null -> onClose()
                book.find -> book.closeFind()
                book.hasBack -> book.returnToLink()
                !book.chrome -> book.chrome=true
                else -> onClose()
            }
        }
        Surface(Modifier.fillMaxSize().semantics { paneTitle="Leitor de PDF" },color=c.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                if(book?.find==true) SearchStrip(book)
                else if(book==null || book.chrome) DocumentBar(entry.title,book,onClose,onSave,saving)
                Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().background(c.surfaceContainerHigh),contentAlignment=Alignment.Center){
                    when {
                        failure!=null -> Column(Modifier.padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            Text(failure.orEmpty());TextButton({attempt++}){Text("Tentar novamente")}
                        }
                        book==null -> Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
                            CircularProgressIndicator()
                            if(received>=1048576)Text("${received/1048576} MiB",style=type.labelLarge)
                            TextButton(onClose){Text("Cancelar")}
                        }
                        else -> {
                            val label="Página ${book.page+1} de ${book.count}"
                            Box(Modifier.fillMaxSize().semantics {
                                contentDescription=label
                                stateDescription="Zoom de ${(book.zoom*100).roundToInt()}%"
                                onClick("Mostrar ou ocultar controles"){book.chrome=!book.chrome;true}
                                scrollBy { dx,dy -> book.flow.pan(-dx,-dy);book.changed();true }
                                customActions=listOf(CustomAccessibilityAction("Página seguinte") {
                                    if(book.page+1<book.count){book.go(book.page+1);true}else false
                                },CustomAccessibilityAction("Página anterior") {
                                    if(book.page>0){book.go(book.page-1);true}else false
                                })
                            }) { AndroidView(factory={PaperCanvas(it,book)},modifier=Modifier.fillMaxSize()) }
                            if(book.pageError)Surface(shape=MaterialTheme.shapes.large){TextButton(book::retry){Text("Recarregar página")}}
                            else if(book.busy)CircularProgressIndicator(Modifier.size(32.dp))
                        }
                    }
                }
                if(book!=null && book.chrome && !book.find) ReadingControls(book)
            }
        }
        if(book!=null){
            book.url?.let {PdfWebLink(it){book.url=null}}
            book.pageText?.let { text ->
                CampusAlert(onDismissRequest={book.pageText=null},title={Text("Texto da página")},text={
                    if(text.isBlank()) Text("Esta página não tem texto selecionável.")
                    else SelectionContainer {Text(text,Modifier.verticalScroll(rememberScrollState()))}
                },confirmButton={TextButton({book.pageText=null}){Text("Fechar")}})
            }
            book.message?.let { message -> CampusAlert(onDismissRequest={book.message=null},text={Text(message)},
                confirmButton={TextButton({book.message=null}){Text("Fechar")}}) }
        }
    }
}

@Composable private fun DocumentBar(title:String,b:PaperSession?,onClose:()->Unit,onSave:()->Unit,saving:Boolean){
    var options by remember { mutableStateOf(false) };var list by remember {mutableStateOf(false)}
    Row(Modifier.fillMaxWidth().padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically){
        IconButton(onClose){Icon(Icons.Rounded.Close,"Fechar PDF")}
        Text(title,Modifier.weight(1f),style=type.titleMedium,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
        if(b?.hasBack==true)IconButton(b::returnToLink){Icon(Icons.AutoMirrored.Rounded.Undo,"Voltar ao link")}
        if(b?.advanced==true)IconButton({b.find=true}) {Icon(Icons.Rounded.Search,"Pesquisar no PDF")}
        IconButton(onSave,enabled=!saving){if(saving)CircularProgressIndicator(Modifier.size(22.dp).semantics{contentDescription="Salvando PDF"},strokeWidth=2.dp) else Icon(Icons.Rounded.Download,"Salvar PDF")}
        if(b!=null)Box {
            IconButton({options=true}){Icon(Icons.Rounded.MoreVert,"Opções de leitura")}
            DropdownMenu(options,{options=false}){
                DropdownMenuItem({Text("Tela cheia")},{options=false;b.chrome=false},leadingIcon={Icon(Icons.Rounded.Fullscreen,null)})
                if(b.advanced){
                    DropdownMenuItem({Text("Texto da página")},{options=false;b.readText()},enabled=!b.loadingText,leadingIcon={Icon(Icons.Rounded.TextFields,null)})
                }
                if(!b.links[b.page].isNullOrEmpty())DropdownMenuItem({Text("Links da página")},{options=false;list=true},leadingIcon={Icon(Icons.Rounded.Link,null)})
            }
            if(list) CampusAlert(onDismissRequest={list=false},title={Text("Links da página")},text={
                Column(Modifier.verticalScroll(rememberScrollState())){
                    b.links[b.page].orEmpty().distinctBy{it.page to it.url}.forEach {link->
                        TextButton({list=false;b.follow(link)},Modifier.fillMaxWidth()){
                            Text(link.url?:"Página ${(link.page?:0)+1}",Modifier.fillMaxWidth(),maxLines=3,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
            },confirmButton={TextButton({list=false}){Text("Fechar")}})
        }
    }
}

@Composable private fun ReadingControls(b:PaperSession){
    var jump by remember {mutableStateOf(false)}
    Row(Modifier.fillMaxWidth().background(c.surface).padding(horizontal=8.dp,vertical=2.dp),
        horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
        FilledTonalButton({jump=true},Modifier.heightIn(min=48.dp).semantics {
            contentDescription="Ir para página";stateDescription="Página ${b.page+1} de ${b.count}"
        },contentPadding=PaddingValues(horizontal=14.dp)) {Text("${b.page+1} / ${b.count}",style=type.labelLarge)}
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState(),reverseScrolling=true),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.End){
            IconButton({b.zoomTo(b.zoom/1.6f)},enabled=b.zoom>1f){Icon(Icons.Rounded.Remove,"Diminuir zoom")}
            TextButton({b.zoomTo(1f)},Modifier.heightIn(min=48.dp).semantics {contentDescription="Ajustar à largura"}){
                Text("${(b.zoom*100).roundToInt()}%",style=type.labelLarge)
            }
            IconButton({b.zoomTo(b.zoom*1.6f)},enabled=b.zoom<32f){Icon(Icons.Rounded.Add,"Aumentar zoom")}
        }
    }
    if(jump)PageDialog(b.count,{jump=false}){jump=false;b.go(it)}
}

private fun PaperSession.closeFind(){stopSearch();find=false;query="";chrome=true}
@Composable private fun SearchStrip(b:PaperSession){
    val focus=remember{FocusRequester()};val manager=LocalFocusManager.current
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        IconButton({b.closeFind()}){Icon(Icons.Rounded.Close,"Fechar pesquisa")}
        TextField(b.query,{if(it.length<=120)b.search(it)},Modifier.weight(1f).focusRequester(focus),singleLine=true,
            placeholder={Text("Pesquisar",maxLines=1)},keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
            keyboardActions=KeyboardActions(onSearch={manager.clearFocus();b.showHit(maxOf(0,b.index))}),
            colors=TextFieldDefaults.colors(focusedContainerColor=c.surface,unfocusedContainerColor=c.surface))
        if(b.searching)CircularProgressIndicator(Modifier.padding(6.dp).size(18.dp),strokeWidth=2.dp)
        if(b.hits.isNotEmpty())Text("${b.index+1}/${b.hits.size}${if(b.partial)"+" else ""}",style=type.labelMedium)
        IconButton({manager.clearFocus();b.showHit(b.index-1)},enabled=b.hits.isNotEmpty()){Icon(Icons.Rounded.KeyboardArrowUp,"Resultado anterior")}
        IconButton({manager.clearFocus();b.showHit(b.index+1)},enabled=b.hits.isNotEmpty()){Icon(Icons.Rounded.KeyboardArrowDown,"Próximo resultado")}
    }
    if(!b.searching && b.query.isNotBlank() && b.hits.isEmpty())Text(if(b.partial)"Busca incompleta" else "Nenhum resultado",Modifier.padding(horizontal=16.dp,vertical=6.dp),style=type.bodyMedium)
    LaunchedEffect(focus){focus.requestFocus()}
}

@Composable
private fun PageDialog(count: Int, dismiss: () -> Unit, go: (Int) -> Unit) {
    val focus = remember { FocusRequester() }
    var input by rememberSaveable { mutableStateOf("") }
    val index = pdfIndex(input, count)
    CampusAlert(onDismissRequest = dismiss, title = { Text("Ir para página") }, text = {
        OutlinedTextField(input, { if (it.length <= 10 && it.all(Char::isDigit)) input = it },
            modifier = Modifier.focusRequester(focus),
            label = { Text("Página de 1 a $count") }, singleLine = true, isError = input.isNotEmpty() && index == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { index?.let(go) }))
        LaunchedEffect(focus) { focus.requestFocus() }
    }, confirmButton = { Button({ index?.let(go) }, enabled = index != null) { Text("Ir") } },
        dismissButton = { TextButton(dismiss) { Text("Cancelar") } })
}
