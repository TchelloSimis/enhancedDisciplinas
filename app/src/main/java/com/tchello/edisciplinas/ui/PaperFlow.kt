package com.tchello.edisciplinas.ui

import kotlin.math.*

internal data class PaperPlace(val index:Int=0,val fraction:Float=0f,val scale:Float=1f,val horizontal:Float=0f)
internal data class PaperPoint(val index:Int,val x:Float,val y:Float)
internal data class PaperSlot(val index:Int,val x:Float,val y:Float,val w:Float,val h:Float) {
    val bottom get()=y+h
    fun patch(vw:Int,vh:Int,extra:Boolean):PdfRegion {
        val k=minOf(1.0,4092.0/max(vw,vh),sqrt(PDF_DETAIL_PIXELS.toDouble()/(vw+3)/(vh+3)))
        val fw=(w*k).roundToInt().coerceAtLeast(1);val fh=(h*k).roundToInt().coerceAtLeast(1)
        val cw=min(fw,ceil(vw*k).toInt()+2);val ch=min(fh,ceil(vh*k).toInt()+2)
        val margin=if(extra)min(1.36,sqrt(PDF_DETAIL_PIXELS.toDouble()/cw/ch)) else 1.0
        val rw=minOf(fw,4096,(cw*margin).toInt());val rh=minOf(fh,4096,(ch*margin).toInt())
        return PdfRegion(fw,fh,((-x*k).toInt()-(rw-cw)/2).coerceIn(0,fw-rw),
            ((-y*k).toInt()-(rh-ch)/2).coerceIn(0,fh-rh),rw,rh)
    }
}

/** Positions are local to the top visible sheet. No giant canvas, cumulative offset or
 * full-document scan. Unknown page dimensions are measured on demand, never on the UI thread. */
internal class PaperFlow(val count:Int,private val gap:Float) {
    init { require(count>0 && gap>=0f) }
    private val ratios=mutableMapOf<Int,Float>()
    var width=1;private set
    var height=1;private set
    var scale=1f;private set
    var anchor=0;private set
    var top=0f;private set
    private var left=0f
    private val span get()=width*scale
    private fun tall(i:Int)=(span*(ratios[i]?:1.4142f)).coerceIn(1f,100_000_000f)
    fun place()=PaperPlace(anchor,-top/tall(anchor),scale,left/span)
    fun restore(place:PaperPlace){
        anchor=place.index.coerceIn(0,count-1);scale=place.scale.coerceIn(1f,32f)
        left=span*place.horizontal;top=-tall(anchor)*place.fraction;bound()
    }
    fun resize(w:Int,h:Int) {if(w<=0 || h<=0)return;val p=place();width=w;height=h;restore(p)}
    fun measure(i:Int,w:Int,h:Int) {
        if(w<=0 || h<=0 || i !in 0 until count)return
        val old=place();ratios[i]=h.toFloat()/w;restore(old)
    }
    fun visible():List<PaperSlot> = buildList {
        var y=top;var i=anchor
        while(i<count && y<height && size<64){val h=tall(i);if(y+h>0)add(PaperSlot(i,left,y,span,h));y+=h+gap;i++}
    }
    fun point(x:Float,y:Float):PaperPoint? {
        val s=visible().firstOrNull{y>=it.y && y<it.bottom && x>=it.x && x<it.x+it.w}?:return null
        return PaperPoint(s.index,(x-s.x)/s.w,(y-s.y)/s.h)
    }
    fun current()=visible().maxByOrNull {min(height.toFloat(),it.bottom)-max(0f,it.y)}?.index?:anchor
    fun jump(page:Int,x:Float=0f,y:Float=0f,keepZoom:Boolean=false) {
        if(!keepZoom)scale=1f
        anchor=page.coerceIn(0,count-1);left=width*.5f-x*span;top=-y.coerceIn(0f,1f)*tall(anchor);bound()
    }
    fun pan(dx:Float,dy:Float){if(!dx.isFinite()||!dy.isFinite())return;left+=dx;top+=dy;bound()}
    fun zoom(value:Float,cx:Float,cy:Float){
        if(!value.isFinite()||!cx.isFinite()||!cy.isFinite())return
        val page=visible().lastOrNull{it.y<=cy}?:return
        val ratio=value.coerceIn(1f,32f)/scale
        left=cx+(left-cx)*ratio;anchor=page.index;top=cy+(page.y-cy)*ratio
        scale=value.coerceIn(1f,32f);bound()
    }
    private fun bound(){
        left=left.coerceIn(width-span,0f)
        while(anchor>0 && top>0f){anchor--;top-=tall(anchor)+gap}
        if(anchor==0)top=min(top,0f)
        while(anchor<count-1 && top+tall(anchor)+gap<=0){top+=tall(anchor)+gap;anchor++}
        var end=top+tall(anchor);var i=anchor
        while(end<height && i<count-1){i++;end+=gap+tall(i)}
        if(i==count-1 && end<height){
            top+=height-end
            while(anchor>0 && top>0f){anchor--;top-=tall(anchor)+gap}
            if(anchor==0)top=min(top,0f)
        }
    }
}
