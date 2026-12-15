package com.tchello.edisciplinas.ui
import org.junit.Test
import org.junit.Assert.*
class ImageFitTest {
    @Test fun originalOrBoundedWithoutAspectLoss() {
        assertEquals(1200 to 800,imageFit(1200,800))
        for ((w,h) in listOf(9000 to 6000,3000 to 32000,4600 to 4700,64000 to 900)) {
            val (x,y)=imageFit(w,h)
            assertTrue(x<=4096 && y<=4096 && x*y<=6000000)
            assertTrue(kotlin.math.abs(x*h.toLong()-y*w.toLong())<=w+h)
        }
        assertThrows(IllegalArgumentException::class.java){imageFit(0,9)}
        assertThrows(IllegalArgumentException::class.java){imageFit(64000,64000)}
    }
    @Test fun zoomAtPointerThenConstrainAndReset() {
        val a=PhotoPose().move(3f,100f,0f,0f,0f,720f,1200f,720f,360f)
        assertEquals(-200f,a.x,0f);assertEquals(0f,a.y,0f)
        assertEquals(720f,a.move(3f,0f,0f,4000f,0f,720f,1200f,720f,360f).x,0f)
        assertEquals(PhotoPose(),a.move(1f,0f,0f,0f,0f,720f,1200f,720f,360f))
    }
}
