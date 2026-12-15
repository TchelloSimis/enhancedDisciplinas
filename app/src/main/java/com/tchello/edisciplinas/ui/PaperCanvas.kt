package com.tchello.edisciplinas.ui

import android.content.Context
import android.graphics.*
import android.view.*
import android.widget.OverScroller
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlin.math.*

/** One viewport, not a View per page. Both pointer hit-testing and drawing use the same
 * PaperSlot in pixels; the document remains anchored under the pinch centroid. */
internal class PaperCanvas(context:Context,private val book:PaperSession):View(context) {
    private val flow get()=book.flow
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val marker=Paint(Paint.ANTI_ALIAS_FLAG)
    private val density=resources.displayMetrics.density
    private val target=RectF()
    private val scroll=OverScroller(context)
    private var lastX=0;private var lastY=0
    private var scaling=false
    private var focusX=0f;private var focusY=0f
    private var multiple=false
    private val zoom=ScaleGestureDetector(context,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
        override fun onScaleBegin(d:ScaleGestureDetector):Boolean {
            halt();focusX=d.focusX;focusY=d.focusY;scaling=true;return true
        }
        override fun onScale(d:ScaleGestureDetector):Boolean {
            flow.zoom(flow.scale*d.scaleFactor,focusX,focusY);flow.pan(d.focusX-focusX,d.focusY-focusY)
            focusX=d.focusX;focusY=d.focusY;book.changed();return true
        }
        override fun onScaleEnd(d:ScaleGestureDetector){scaling=false}
    }).apply {isQuickScaleEnabled=false}
    private val gestures=GestureDetector(context,object:GestureDetector.SimpleOnGestureListener(){
        override fun onDown(e:MotionEvent):Boolean {halt();return true}
        override fun onScroll(start:MotionEvent?,end:MotionEvent,dx:Float,dy:Float):Boolean {
            if(!scaling && end.pointerCount==1){flow.pan(-dx,-dy);book.changed()};return true
        }
        override fun onFling(start:MotionEvent?,end:MotionEvent,vx:Float,vy:Float):Boolean {
            if(scaling || multiple)return false
            lastX=0;lastY=0
            scroll.fling(0,0,if(flow.scale>1f)vx.toInt() else 0,vy.toInt(),-1000000,1000000,-1000000,1000000)
            postInvalidateOnAnimation();return true
        }
        override fun onSingleTapConfirmed(e:MotionEvent):Boolean {
            if(isAttachedToWindow && !multiple)book.tap(e.x,e.y);return true
        }
        override fun onDoubleTap(e:MotionEvent):Boolean {book.zoomTo(if(flow.scale>1.01f)1f else 2.5f,e.x,e.y);return true}
    }).apply {setIsLongpressEnabled(false)}
    init {isFocusable=true;isClickable=true;importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
    override fun onAttachedToWindow(){super.onAttachedToWindow();book.view=this;book.changed()}
    override fun onDetachedFromWindow(){halt();if(book.view===this)book.view=null;super.onDetachedFromWindow()}
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){halt();book.resize(w,h)}
    fun halt(){scroll.forceFinished(true)}
    override fun computeScroll(){
        if(!scroll.computeScrollOffset())return
        val x=scroll.currX;val y=scroll.currY
        if(lastX!=x || lastY!=y){flow.pan((x-lastX).toFloat(),(y-lastY).toFloat());lastX=x;lastY=y;book.changed()}
        postInvalidateOnAnimation()
    }
    override fun performClick():Boolean {super.performClick();book.chrome=!book.chrome;return true}
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(e.actionMasked==MotionEvent.ACTION_DOWN){multiple=false;parent?.requestDisallowInterceptTouchEvent(true)}
        if(e.pointerCount>1)multiple=true
        zoom.onTouchEvent(e);gestures.onTouchEvent(e)
        if(e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_CANCEL){
            parent?.requestDisallowInterceptTouchEvent(false);scaling=false
        }
        return true
    }
    override fun onGenericMotionEvent(e:MotionEvent):Boolean {
        if(e.actionMasked!=MotionEvent.ACTION_SCROLL)return super.onGenericMotionEvent(e)
        val dy=e.getAxisValue(MotionEvent.AXIS_VSCROLL);val dx=e.getAxisValue(MotionEvent.AXIS_HSCROLL)
        if((e.metaState and KeyEvent.META_CTRL_ON)!=0)book.zoomTo(flow.scale*1.18f.pow(dy),e.x,e.y)
        else {halt();flow.pan(dx*56*density,dy*56*density);book.changed()};return true
    }
    override fun onKeyDown(keyCode:Int,event:KeyEvent):Boolean {
        when(keyCode){
            KeyEvent.KEYCODE_PAGE_DOWN,KeyEvent.KEYCODE_SPACE -> flow.pan(0f,-height*.85f)
            KeyEvent.KEYCODE_PAGE_UP -> flow.pan(0f,height*.85f)
            KeyEvent.KEYCODE_DPAD_DOWN -> flow.pan(0f,-64*density)
            KeyEvent.KEYCODE_DPAD_UP -> flow.pan(0f,64*density)
            KeyEvent.KEYCODE_MOVE_HOME -> book.go(0)
            KeyEvent.KEYCODE_MOVE_END -> book.go(flow.count-1)
            KeyEvent.KEYCODE_PLUS,KeyEvent.KEYCODE_EQUALS -> book.zoomTo(flow.scale*1.5f)
            KeyEvent.KEYCODE_MINUS -> book.zoomTo(flow.scale/1.5f)
            else -> return super.onKeyDown(keyCode,event)
        }
        book.changed();return true
    }
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas)
        for(s in flow.visible()){
            canvas.save();canvas.clipRect(s.x,s.y,s.x+s.w,s.bottom);canvas.drawColor(Color.WHITE)
            val base=book.previews[s.index]
            if(base!=null){
                fun draw(part:RenderedPage){
                    val r=part.region;val sx=s.w/r.fullWidth;val sy=s.h/r.fullHeight
                    target.set(s.x+r.left*sx,s.y+r.top*sy,s.x+(r.left+r.width)*sx,s.y+(r.top+r.height)*sy)
                    canvas.drawBitmap(part.image.asAndroidBitmap(),null,target,paint)
                }
                draw(base)
                book.details[s.index]?.takeIf {it.region.fullWidth>base.region.fullWidth && s.w>base.region.width+1}?.let(::draw)
                for(link in book.links[s.index].orEmpty()){
                    val box=link.box;val bottom=s.y+box.b*s.h
                    marker.color=0x99405DB5.toInt();marker.strokeWidth=density
                    canvas.drawLine(s.x+box.l*s.w,bottom,s.x+box.r*s.w,bottom,marker)
                }
                for((index,hit) in book.hits.withIndex())if(hit.page==s.index){
                    marker.color=if(index==book.index)0x99FF9C32.toInt() else 0x67FFDD36
                    for(r in hit.boxes)canvas.drawRect(s.x+s.w*r.l,s.y+s.h*r.t,s.x+s.w*r.r,s.y+s.h*r.b,marker)
                }
            }
            canvas.restore()
        }
    }
}
