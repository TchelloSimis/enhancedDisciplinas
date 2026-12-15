package com.tchello.edisciplinas.ui

import kotlin.math.sqrt

internal fun imageFit(w:Int,h:Int):Pair<Int,Int> {
    require(w in 1..65535 && h in 1..65535 && w.toLong()*h<=160_000_000L)
    val fit=minOf(1.0,4096.0/maxOf(w,h),sqrt(6_000_000.0/w/h))
    return maxOf(1,(w*fit).toInt()) to maxOf(1,(h*fit).toInt())
}

internal data class PhotoPose(val scale:Float=1f,val x:Float=0f,val y:Float=0f) {
    fun move(request:Float,cx:Float,cy:Float,dx:Float,dy:Float,w:Float,h:Float,fw:Float,fh:Float):PhotoPose {
        val next=request.coerceIn(1f,10f)
        if(next==1f)return PhotoPose()
        fun axis(value:Float,c:Float,delta:Float,viewport:Float,fit:Float):Float {
            val edge=maxOf(0f,(fit*next-viewport)/2f)
            return (c+(value-c)*(next/scale)+delta).coerceIn(-edge,edge)
        }
        return PhotoPose(next,axis(x,cx,dx,w,fw),axis(y,cy,dy,h,fh))
    }
}
