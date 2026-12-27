package id.onair.mobile

import org.junit.Assert.*
import org.junit.Test

class StreamConfigTest {
    @Test fun createsMediaMtxPublishUrl() {
        val config = StreamConfig("rtmp://192.0.2.1:1936", "live/mobile-01", "mobile-01", "test_123")
        assertNull(config.validationError())
        assertEquals("rtmp://192.0.2.1:1936/live/mobile-01?user=mobile-01&pass=test_123", config.endpoint())
        assertEquals("rtmps://example.com/live/mobile-01", StreamConfig("rtmps://example.com/").endpoint())
    }
    @Test fun rejectsInvalidEndpoints() {
        listOf("", "http://example.com", "rtmp://a:70000", "rtmp://example.com/live",
            "rtmp://example.com#fragment", "rtmp://user:pass@example.com", "rtmp://example.com?pass=x",
            "rtmp://bad host").forEach { assertNotNull(it, StreamConfig(it).validationError()) }
        assertNotNull(StreamConfig("rtmp://example.com", "broadcast-test").validationError())
        assertNotNull(StreamConfig("rtmp://example.com", username="mobile").validationError())
        assertNotNull(StreamConfig("rtmp://example.com", username="mobile", password="a&b").validationError())
    }
    @Test fun doesNotExposeSecretsInToString() {
        val c = StreamConfig("rtmp://server", username="mobile-user", password="secret")
        assertFalse(c.toString().contains("secret"))
        assertFalse(c.toString().contains("server"))
        assertFalse(c.toString().contains("mobile-user"))
    }
    @Test fun validatesEncodingSettingsAndRatios() {
        assertNotNull(StreamConfig("rtmp://example.com", fps=20).validationError())
        assertNotNull(StreamConfig("rtmp://example.com", bitrateKbps=499).validationError())
        assertNotNull(StreamConfig("rtmp://example.com", bitrateKbps=4001).validationError())
        assertEquals(3f/4f, StreamConfig(resolution=Resolution.SD, portrait=true).previewRatio, 0.001f)
        assertEquals(16f/9f, StreamConfig().previewRatio, 0.001f)
    }
    @Test fun recoversEstablishedSessionsAndRejectsUnreadableCredentials() {
        assertFalse(shouldRetry(3, false))
        assertTrue(shouldRetry(100, true))
        assertTrue(shouldRetry(2, false))
        val lost = StreamConfig("rtmp://example.com", credentialsUnavailable = true)
        assertNotNull(lost.validationError())
        assertNull(lost.copy(username = "mobile", password = "valid").validationError())
    }
    @Test fun rotatingCameraSeparatesPhysicalPositionFromOutputShape() {
        assertEquals(0, cameraRotation(2, 270))
        assertEquals(90, cameraRotation(92, 0))
        assertEquals(270, cameraRotation(272, 0))
        assertEquals(180, cameraRotation(181, 0))
        assertEquals(0, cameraRotation(45, 0))
        assertEquals(90, cameraRotation(-1, 90))
        assertTrue(isCameraPortrait(0))
        assertFalse(isCameraPortrait(90))
    }
    @Test fun fillsLandscapeWithoutDistortingPortraitInput() {
        val landscape = cameraViewport(720, 1280, 1280, 720, true)
        assertEquals(1280, landscape.width)
        assertEquals(2276, landscape.height)
        assertEquals(0, landscape.x)
        assertEquals(-778, landscape.y)
        val preview = cameraViewport(720, 1280, 640, 360, true)
        assertEquals(640, preview.width)
        assertTrue(preview.height >= 360)
        assertTrue(preview.y < 0)
        val fit = cameraViewport(720, 1280, 1280, 720, false)
        assertEquals(405, fit.width)
        assertEquals(720, fit.height)
        assertEquals(FrameViewport(0, 0, 1280, 720), cameraViewport(1280, 720, 1280, 720, true))
        val portrait = cameraViewport(1280, 720, 720, 1280, true)
        assertEquals(1280, portrait.height)
        assertEquals(2276, portrait.width)
        assertTrue(portrait.x < 0)
        assertTrue(StreamConfig().fillFrame)
    }
    @Test fun adaptiveBitrateStaysWithinSelectedLimit() {
        assertEquals(1_000_000, startingBitrate(1_500_000))
        assertEquals(500_000, startingBitrate(500_000))
        assertEquals(750_000, reduceBitrate(1_000_000, 1_500_000))
        assertEquals(500_000, reduceBitrate(550_000, 1_500_000))
        assertEquals(1_500_000, recoverBitrate(1_480_000, 1_500_000))
        assertEquals("Waktu tunggu jaringan habis", connectionFailureSummary("Socket timeout"))
        assertFalse(connectionFailureSummary("rtmp://secret").contains("secret"))
    }
    @Test fun backoffAndAuthentication() {
        assertEquals(listOf(2000L,5000L,10000L,20000L,30000L,30000L), (0..5).map(::reconnectDelayMs))
        assertTrue(isAuthFailure("Authentication failed"))
        assertTrue(isAuthFailure("NetStream.Publish.BadName"))
        assertFalse(isAuthFailure("Socket timeout"))
        assertEquals(3, MAX_CONNECT_FAILURES)
    }
}
