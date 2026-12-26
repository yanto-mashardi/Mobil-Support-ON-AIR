package id.onair.mobile

import org.junit.Assert.*
import org.junit.Test

class StreamConfigTest {
    @Test fun acceptsRtmpAndRtmps() {
        assertNull(StreamConfig("rtmp://192.0.2.1:1936/live/mobile-01").validationError())
        assertNull(StreamConfig("rtmps://example.com/live/mobile-01?user=mobile&pass=demo").validationError())
    }
    @Test fun rejectsInvalidEndpoints() {
        listOf("", "http://example.com/live", "rtmp://example.com", "rtmp://a:70000/live",
            "rtmp://example.com/live#fragment", "rtmp://bad host/live").forEach {
            assertNotNull(it, StreamConfig(it).validationError())
        }
    }
    @Test fun doesNotExposeSecretsInToString() {
        val c = StreamConfig("rtmp://server/live/key?pass=secret")
        assertFalse(c.toString().contains("secret"))
        assertFalse(c.toString().contains("server"))
    }
    @Test fun validatesEncodingSettings() {
        assertNotNull(StreamConfig("rtmp://example.com/a", fps=20).validationError())
        assertNotNull(StreamConfig("rtmp://example.com/a", bitrateKbps=499).validationError())
        assertNotNull(StreamConfig("rtmp://example.com/a", bitrateKbps=4001).validationError())
    }
    @Test fun backoffCapsAtThirtySeconds() {
        assertEquals(listOf(2000L,5000L,10000L,20000L,30000L,30000L), (0..5).map(::reconnectDelayMs))
        assertEquals(30000L, reconnectDelayMs(100))
    }
}
