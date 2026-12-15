package com.tchello.edisciplinas.ui

import android.graphics.pdf.PdfRenderer
import androidx.compose.runtime.*
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// The activity owns this session, not the individual pages. All state changes on Main.
// All PdfRenderer operations, including text and navigation, share the same exclusive lease.
internal class PaperSession(private val renderer:PdfRenderer,private val text:PaperText?,private val destinations:PaperDestinations,
                           private val scope:CoroutineScope, gap:Float,private val memory:PaperMemory) {
    val flow=PaperFlow(renderer.pageCount,gap)
    val count get()=flow.count
    val advanced get()=text!=null
    val previews=PdfPageCache<RenderedPage>(16*1024*1024,64){it.bytes}
    val details=PdfPageCache<RenderedPage>(20*1024*1024){it.bytes}
    val links=mutableStateMapOf<Int,List<PaperLink>>()
    private val failed=mutableSetOf<Int>()
    private val requests=Channel<Unit>(Channel.CONFLATED)
    private val mutex=Mutex()
    private val history=ArrayDeque<PaperPlace>()
    private var scanning:Job?=null
    private var jumping:Job?=null
    var view:PaperCanvas?=null
    var page by mutableIntStateOf(0);private set
    var zoom by mutableFloatStateOf(1f);private set
    var hasBack by mutableStateOf(false);private set
    var chrome by mutableStateOf(true)
    var url by mutableStateOf<String?>(null)
    var pageText by mutableStateOf<String?>(null)
    var loadingText by mutableStateOf(false)
    var busy by mutableStateOf(true);private set
    var pageError by mutableStateOf(false);private set
    var find by mutableStateOf(false)
    var query by mutableStateOf("")
    var hits by mutableStateOf<List<PaperHit>>(emptyList());private set
    var index by mutableIntStateOf(-1);private set
    var searching by mutableStateOf(false);private set
    var partial by mutableStateOf(false);private set
    var message by mutableStateOf<String?>(null)
    private var sized=false
    private var generation=0
    private val screen get()=IntSize(flow.width,flow.height)
    private suspend fun <T> io(action:()->T):T = mutex.withLock {withContext(Dispatchers.IO){action()}}
    fun resize(w:Int,h:Int) {
        if(w<=0 || h<=0)return
        flow.resize(w,h)
        if(!sized){sized=true;flow.restore(memory.place)}
        changed()
    }
    fun changed(queue:Boolean=true){
        if(!sized)return
        memory.place=flow.place();page=flow.current();zoom=flow.scale
        pageError=page in failed;busy=previews[page]==null && !pageError
        view?.invalidate();if(queue)requests.trySend(Unit)
    }
    fun zoomTo(value:Float,x:Float=flow.width/2f,y:Float=flow.height/2f){
        view?.halt();flow.zoom(value,x,y);changed()
    }
    fun retry(){failed.remove(page);changed()}
    fun go(i:Int){
        if(i !in 0 until count)return
        jumping?.cancel();view?.halt();flow.jump(i);changed()
    }
    fun returnToLink(){
        jumping?.cancel();view?.halt();history.removeLastOrNull()?.let {flow.restore(it);changed()}
        hasBack=history.isNotEmpty()
    }
    fun tap(x:Float,y:Float){
        val p=flow.point(x,y)
        val link=p?.let {links[it.index]?.firstOrNull {a->a.box.contains(it)}}
        if(link==null){chrome=!chrome;return}
        follow(link)
    }
    fun follow(link:PaperLink){
        link.url?.let {url=it;return}
        val i=link.page?.takeIf {it in 0 until count}?:return
        jumping?.cancel();view?.halt()
        if(history.size>=32)history.removeFirst()
        history.addLast(flow.place());hasBack=true
        flow.jump(i);changed()
        if(link.targetY>0f) jumping=scope.launch {
            val h=try{io{renderer.openPage(i).use{it.height}}}catch(c:CancellationException){throw c}catch(_:Exception){return@launch}
            if(h>0 && link.targetY<h && flow.current()==i){flow.jump(i,y=(link.targetY/h-.03f).coerceAtLeast(0f));changed()}
        }
    }
    fun stopSearch(){
        scanning?.cancel();generation++;searching=false;hits=emptyList();index=-1;partial=false;view?.invalidate()
    }
    fun search(term:String){
        stopSearch();query=term
        val source=text?:return;val q=term.trim();if(q.isEmpty())return
        val ticket=generation;searching=true
        scanning=scope.launch {
            delay(260)
            val found=ArrayList<PaperHit>()
            for(i in 0 until count){
                ensureActive()
                val result=try{io{source.search(i,q)}}catch(c:CancellationException){throw c}
                    catch(_:Exception){partial=true;continue}catch(_:OutOfMemoryError){partial=true;break}
                if(ticket!=generation)return@launch
                if(result.isNotEmpty()){
                    found.addAll(result.take(5000-found.size))
                    if(index<0 || found.size<80 || i%8==0){hits=found.toList();if(index<0)showHit(0)}
                    if(found.size>=5000 || result.size>=2000){partial=true;break}
                }
                yield()
            }
            if(ticket==generation){hits=found.toList();searching=false;view?.invalidate()}
        }
    }
    fun showHit(number:Int){
        if(hits.isEmpty())return
        index=(number+hits.size)%hits.size
        val hit=hits[index];val box=hit.boxes.first();val y=(box.t-.15f/flow.scale).coerceAtLeast(0f)
        jumping?.cancel();view?.halt();flow.jump(hit.page,(box.l+box.r)*.5f,y,true);changed()
    }
    fun readText(){
        val source=text?:return;val at=page;if(loadingText)return
        loadingText=true
        scope.launch {
            try {pageText=io{source.text(at)}.trim()}
            catch(c:CancellationException){throw c}catch(_:Exception){message="Não foi possível extrair o texto."}
            finally {loadingText=false}
        }
    }
    suspend fun serve(){
        for (signal in requests){
            val dims=screen
            val active=flow.visible().sortedBy{if(it.index==page)0 else 1}
            for(slot in active){
                val i=slot.index
                if(i in failed || flow.visible().none{it.index==i})continue
                if(previews[i]==null){
                    val image=try{io{renderPage(renderer,i,dims)}}catch(c:CancellationException){throw c}
                        catch(_:OutOfMemoryError){previews.clear();details.clear();null}catch(_:Exception){null}
                    if(image==null){failed+=i;changed();continue}
                    val before=flow.visible().map { it.index }
                    previews[i]=image;flow.measure(i,image.width,image.height)
                    changed(queue=flow.visible().map { it.index }!=before)
                }
                if(i !in links) {
                    links[i]=io {
                        val native=try{text?.links(i).orEmpty()}catch(_:Exception){emptyList()}
                        native + destinations.links(i).filterNot {a -> native.any {it.page==a.page && it.box==a.box}}
                    }
                    view?.invalidate()
                }
            }
            if(links.size>64){val keep=flow.visible().mapTo(hashSetOf()){it.index};links.keys.retainAll(keep)}
            // Conflate a pinch burst before refining. A bounded viewport replaces an unbounded
            // zoom bitmap; renderPage maps PDF points straight into this window from the source.
            if(flow.scale>1f)delay(48)
            for(slot in flow.visible().sortedBy{if(it.index==page)0 else 1}){
                val i=slot.index;val base=previews[i]?:continue
                val want=slot.patch(flow.width,flow.height,false)
                if(base.region.fullWidth>=want.fullWidth && base.region.fullHeight>=want.fullHeight || details[i]?.region?.covers(want)==true)continue
                val patch=slot.patch(flow.width,flow.height,true)
                val sharp=try{io{renderPage(renderer,i,dims,patch)}}catch(c:CancellationException){throw c}
                    catch(_:OutOfMemoryError){details.clear();null}catch(_:Exception){null}
                if(sharp!=null && flow.visible().any{it.index==i}){details[i]=sharp;view?.invalidate()}
            }
        }
    }
}
internal class PaperMemory(var place:PaperPlace=PaperPlace())