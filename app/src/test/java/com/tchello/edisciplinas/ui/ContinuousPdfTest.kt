package com.tchello.edisciplinas.ui
import org.junit.Assert.*
import org.junit.Test

class ContinuousPdfTest {
    private fun paper()=PaperFlow(2000,10f).apply { resize(720,1200);for(i in 0..5)measure(i,600,800) }
    @Test fun twoPagesInOneViewportWithAnActualContinuousBoundary() {
        val f=paper();assertEquals(listOf(0,1),f.visible().map{it.index});f.pan(0f,-600f)
        assertEquals(-600f,f.visible()[0].y,.01f);assertEquals(370f,f.visible()[1].y,.01f)
        assertEquals(1,f.current());f.pan(0f,-370f);assertEquals(1,f.anchor);assertEquals(0f,f.top,.01f)
        f.pan(0f,2000f);assertEquals(0,f.anchor);assertEquals(0f,f.top,0f)
    }
    @Test fun pageUnderFingersStaysPinnedAcrossZoomEvenOnSecondPage() {
        val f=paper();val point=f.point(535f,1100f)!!;assertEquals(1,point.index)
        f.zoom(16f,535f,1100f);val after=f.point(535f,1100f)!!
        assertEquals(point.x,after.x,.0001f);assertEquals(point.y,after.y,.0001f);assertEquals(point.index,after.index)
        f.zoom(99f,300f,460f);assertEquals(32f,f.scale,0f);f.zoom(.5f,300f,460f);assertEquals(1f,f.scale,0f)
    }
    @Test fun jumpAndRestoreWithoutSummingPrecedingPages() {
        val f=paper();f.jump(1620);f.measure(1620,500,50000);f.zoom(18f,350f,300f);f.pan(-300f,-8700f)
        val a=f.place();f.resize(1200,720);assertEquals(a.index,f.anchor);assertEquals(a.fraction,f.place().fraction,.00001f)
        f.jump(1);f.restore(a);assertEquals(1620,f.anchor);assertEquals(a.fraction,f.place().fraction,.00001f)
        f.jump(999999);assertEquals(1999,f.anchor);f.pan(0f,-1000000f);assertEquals(1200f.coerceAtMost(f.height.toFloat()),f.visible().last().bottom,1f)
    }
    @Test fun linkHitAndZoomedRegionStayInPageSpace() {
        val f=paper();f.zoom(32f,360f,400f);val p=f.visible().first();val a=f.point(360f,400f)!!
        assertEquals(.5f,a.x,.00001f);assertEquals(400f/960,a.y,.00001f)
        val r=p.patch(720,1200,true);assertTrue(r.width.toLong()*r.height<=PDF_DETAIL_PIXELS)
        assertTrue(r.fullWidth>20000 && r.left>0 && r.top>0);assertTrue(r.covers(p.patch(720,1200,false)))
        f.jump(0);assertNull(f.point(220f,965f))
    }
    @Test fun shortLastPageBottomClampAndTallScans() {
        val f=PaperFlow(3,8f);f.resize(800,1000);f.measure(0,800,1400);f.measure(1,800,2000);f.measure(2,800,550)
        f.jump(2);assertEquals(2,f.current());assertEquals(1000f,f.visible().last().bottom,.01f)
        f.jump(1);f.pan(0f,-300f);f.zoom(15f,325f,375f);val a=f.place();f.measure(1,800,2300);assertEquals(a.fraction,f.place().fraction,.00001f)
    }
}
