package com.tchello.edisciplinas.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.tchello.edisciplinas.Entry
import com.tchello.edisciplinas.auth.*
import com.tchello.edisciplinas.moodle.previewLimit
import kotlinx.coroutines.*
import java.io.*
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import kotlin.math.roundToInt

internal fun Entry.isPhoto()=preview?.let(::previewType)==PreviewType.IMAGE

private data class Still(val bitmap:Bitmap,val width:Int,val height:Int,val animated:Boolean)

// An unlinked descriptor gives ImageDecoder seekable input and EXIF support without
// retaining either a large ByteArray or a plaintext cache file after process death.
private suspend fun decodeStill(dir:File,load:suspend(OutputStream)->Unit):Still=withContext(Dispatchers.IO) {
    val tmp=File.createTempFile("pic-", ".part", dir)
    try {
        RandomAccessFile(tmp,"rw").use { file ->
            check(tmp.delete())
            load(Channels.newOutputStream(file.channel))
            ensureActive()
            val length = file.length()
            require(length in 1L..previewLimit(PreviewType.IMAGE, Long.MAX_VALUE))
            // Decode the actual payload, not a guessed MIME or a .part extension.
            // A read-only mapping stays seekable without a heap copy or reopening
            // the unlinked descriptor through a content provider.
            val source = ImageDecoder.createSource(file.channel.map(FileChannel.MapMode.READ_ONLY, 0L, length))
            var width=0;var height=0;var animated=false
            val bitmap=ImageDecoder.decodeBitmap(source) { decoder,info,_ ->
                require(info.mimeType.startsWith("image/"))
                width=info.size.width;height=info.size.height;animated=info.isAnimated
                val (w,h)=imageFit(width,height)
                decoder.setTargetSize(w,h)
                decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
            }
            ensureActive()
            Still(bitmap,width,height,animated)
        }
    } finally {tmp.delete()}
}

@Composable internal fun ImageReader(entry:Entry,load:suspend(OutputStream)->Unit,close:()->Unit,
    onSave:(()->Unit)? = null, saving:Boolean = false) {
    val dir=LocalContext.current.cacheDir
    var retry by remember { mutableIntStateOf(0) }
    var image by remember(entry,retry){mutableStateOf<Still?>(null)}
    var error by remember(entry,retry){mutableStateOf<String?>(null)}
    LaunchedEffect(entry,retry) {
        try {image=decodeStill(dir,load)}
        catch(e:CancellationException){throw e}
        catch(_:OutOfMemoryError){error="Memória insuficiente para exibir esta imagem."}
        catch(_:Exception){error="Não foi possível abrir a imagem. Verifique o formato e o tamanho (até 64 MiB)."}
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(close){Icon(Icons.AutoMirrored.Rounded.ArrowBack,"Fechar imagem")}
            Column(Modifier.weight(1f)) {
                Text(entry.title,Modifier.semantics { heading() },style=type.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                image?.let { Text("${it.width} × ${it.height}"+if(it.animated) " · Primeiro quadro" else "",style=type.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (onSave != null) IconButton(onClick = onSave, enabled = !saving) {
                Icon(Icons.Rounded.Download, "Salvar imagem")
            }
        }
        val src=image
        if(src==null) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
            if(error==null)CircularProgressIndicator() else Column(Modifier.padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally){
                Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                TextButton({retry++}){Text("Tentar novamente")}
            }
        } else ZoomPhoto(src,entry.title,Modifier.weight(1f))
    }
}

@Composable private fun ZoomPhoto(src:Still,title:String,modifier:Modifier) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var pose by remember(size,src){mutableStateOf(PhotoPose())}
    val w=size.width.toFloat();val h=size.height.toFloat()
    val fit=minOf(w/src.bitmap.width,h/src.bitmap.height)
    fun move(z:Float,at:Offset=Offset(w/2,h/2),pan:Offset=Offset.Zero) {
        pose=pose.move(z,at.x-w/2,at.y-h/2,pan.x,pan.y,w,h,fit*src.bitmap.width,fit*src.bitmap.height)
    }
    Box(modifier.fillMaxWidth().clipToBounds().onSizeChanged { size=it }
        .pointerInput(size,src){ detectTapGestures(onDoubleTap={move(if(pose.scale>1f)1f else 3f,it)}) }
        .pointerInput(size,src){ detectTransformGestures { center,pan,zoom,_ -> move(pose.scale*zoom,center,pan) } }) {
        Image(src.bitmap.asImageBitmap(),title,Modifier.fillMaxSize().graphicsLayer {
            scaleX=pose.scale;scaleY=pose.scale;translationX=pose.x;translationY=pose.y
        })
    }
    Row(Modifier.fillMaxWidth().padding(vertical=8.dp),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
        IconButton({move(pose.scale/1.6f)},enabled=pose.scale>1f){Icon(Icons.Rounded.Remove,"Reduzir imagem")}
        FilledTonalButton({move(1f)},Modifier.widthIn(min=104.dp).semantics { contentDescription="Ajustar à tela" }) {Text("${(pose.scale*100).roundToInt()}%")}
        IconButton({move(pose.scale*1.6f)},enabled=pose.scale<10f){Icon(Icons.Rounded.Add,"Ampliar imagem")}
    }
}
