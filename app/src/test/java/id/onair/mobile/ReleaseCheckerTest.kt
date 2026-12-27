package id.onair.mobile

import org.junit.Assert.*
import org.junit.Test

class ReleaseCheckerTest {
    @Test fun versionComparison() {
        assertEquals(true, newerVersion("v0.1.10", "0.1.3"))
        assertEquals(false, newerVersion("v0.1.3", "0.1.3"))
        assertEquals(false, newerVersion("v0.1.2", "0.1.3"))
        assertEquals(true, newerVersion("v1.0.0", "0.99.99"))
        assertNull(newerVersion("v0.1.3-debug", "0.1.3"))
        assertNull(newerVersion("v99999999999.1.1", "0.1.3"))
    }
}
