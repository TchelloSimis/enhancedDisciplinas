package suite.updates

import org.junit.Assert.*
import org.junit.Test

class ReleaseTest {
    @Test fun versions() {
        assertTrue(Release.newer("v1.10.0", "1.9.9"))
        assertTrue(Release.newer("v1.0.0", "1.0.0-beta.1"))
        assertFalse(Release.newer("v1.0.0", "1.0.0+2"))
        assertFalse(Release.newer("v1.0.0", "2.0.0"))
        assertFalse(Release.newer("v1.0.1-beta", "1.0.0"))
    }
    @Test fun links() {
        listOf("v1.2.3/../../", "v1.2.3#x", "v1.2.3?x", "https://example.org", "1.02.3", "v1.2.3\n", "").forEach { assertNull(Release.link(it)) }
        assertEquals("https://github.com/TchelloSimis/${Release.REPO}/releases/tag/v2.1.0",Release.link("v2.1.0"))
    }
    @Test fun admission() {
        assertFalse(Release.allow(false,false,false,0,60))
        assertTrue(Release.allow(false,true,false,0,60))
        assertFalse(Release.allow(true,true,true,0,60))
        assertFalse(Release.allow(true,true,false,120,60))
        assertTrue(Release.allow(true,false,false,120,120))
    }
    @Test fun throttle() {
        assertEquals(60L, Release.backoff("20",null,10))
        assertEquals(300L, Release.backoff("180","400",100))
        assertEquals(86400L, Release.backoff("9999999",null,10))
    }
    @Test fun noReleaseIsNotCurrent() {
        assertEquals(Release.Status.EMPTY,Release.status(204))
        assertEquals(Release.Status.MISSING,Release.status(404))
        assertEquals(Release.Status.LIMIT,Release.status(429))
        assertEquals(Release.Status.ERROR,Release.status(503))
        assertEquals(Release.Status.ERROR,Release.status(302))
    }
}
