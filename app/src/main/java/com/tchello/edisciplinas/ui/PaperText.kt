package com.tchello.edisciplinas.ui

import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.graphics.pdf.content.PdfPageGotoLinkContent
import android.graphics.pdf.content.PdfPageLinkContent
import android.graphics.pdf.models.PageMatchBounds
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions

internal data class PaperBox(val l:Float,val t:Float,val r:Float,val b:Float) {
    fun contains(p:PaperPoint)=p.x in l..r && p.y in t..b
}
internal data class PaperLink(val box:PaperBox,val page:Int?=null,val url:String?=null,
                              val targetX:Float=0f,val targetY:Float=0f)
internal data class PaperHit(val page:Int,val boxes:List<PaperBox>)
internal interface PaperText:AutoCloseable {
    fun links(i:Int):List<PaperLink>
    fun search(i:Int,query:String):List<PaperHit>
    fun text(i:Int):String
}
internal fun paperText(pdf:PdfRenderer,aux:ParcelFileDescriptor?):PaperText? = try {
    when {
        Build.VERSION.SDK_INT>=35 -> ModernText(pdf)
        aux!=null && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S)>=13 -> ExtensionText(PdfRendererPreV(aux))
        else -> null
    }
} catch (_:Exception){null} catch (_:LinkageError){null}

private fun RectF.unit(w:Int,h:Int):PaperBox? {
    if(w<=0 || h<=0 || isEmpty || !left.isFinite() || !right.isFinite() || !top.isFinite() || !bottom.isFinite())return null
    val a=PaperBox((left/w).coerceIn(0f,1f),(top/h).coerceIn(0f,1f),(right/w).coerceIn(0f,1f),(bottom/h).coerceIn(0f,1f))
    return a.takeIf {it.l<it.r && it.t<it.b}
}
@Suppress("NewApi")
private fun extract(w:Int,h:Int,web:List<PdfPageLinkContent>,local:List<PdfPageGotoLinkContent>)=buildList {
    for(link in local.take(512)) {
        val d=link.destination
        for(rect in link.bounds.take(16)) rect.unit(w,h)?.let { add(PaperLink(it,page=d.pageNumber,
            targetX=d.getXCoordinate().takeIf(Float::isFinite)?:0f,targetY=d.getYCoordinate().takeIf(Float::isFinite)?:0f)) }
    }
    for(link in web.take(512)) {
        val url=safePdfLink(link.uri.toString())?:continue
        for(rect in link.bounds.take(16))rect.unit(w,h)?.let {add(PaperLink(it,url=url))}
    }
}
@Suppress("NewApi")
private fun matches(i:Int,w:Int,h:Int,list:List<PageMatchBounds>)=list.take(2000).mapNotNull { match ->
    match.bounds.take(32).mapNotNull {it.unit(w,h)}.takeIf {it.isNotEmpty()}?.let {PaperHit(i,it)}
}
@android.annotation.TargetApi(35)
private class ModernText(val pdf:PdfRenderer):PaperText {
    override fun links(i:Int)=pdf.openPage(i).use {extract(it.width,it.height,it.linkContents,it.gotoLinks)}
    override fun search(i:Int,query:String)=pdf.openPage(i).use {matches(i,it.width,it.height,it.searchText(query))}
    override fun text(i:Int)=pdf.openPage(i).use {page -> page.textContents.joinToString("\n"){it.text}.take(200000)}
    override fun close()=Unit
}
@android.annotation.SuppressLint("NewApi")
private class ExtensionText(val pdf:PdfRendererPreV):PaperText {
    override fun links(i:Int)=pdf.openPage(i).use {extract(it.width,it.height,it.linkContents,it.gotoLinks)}
    override fun search(i:Int,query:String)=pdf.openPage(i).use {matches(i,it.width,it.height,it.searchText(query))}
    override fun text(i:Int)=pdf.openPage(i).use {page -> page.textContents.joinToString("\n"){it.text}.take(200000)}
    override fun close()=pdf.close()
}
