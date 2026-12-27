package id.onair.mobile

import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class OsdConfigTest {
    private val zone = TimeZone.getTimeZone("Asia/Jakarta")
    private val at = Calendar.getInstance(zone).apply {
        clear(); set(2026, Calendar.DECEMBER, 27, 15, 40, 12)
    }.timeInMillis

    @Test fun defaultIsDisabled() {
        assertFalse(OsdConfig().enabled)
        assertTrue(OsdConfig().lines(at, zone).isEmpty())
    }

    @Test fun independentTogglesAndFormats() {
        val base = OsdConfig()
        fun stamp(c: OsdConfig) = c.lines(at, zone).values.single().single()
        assertEquals("ON-AIR Mobile", stamp(base.copy(showName = true)))
        assertEquals("27-12-2026", stamp(base.copy(showDate = true)))
        assertEquals("2026-12-27", stamp(base.copy(showDate = true, dateFormat = OsdDateFormat.YMD)))
        assertEquals("Minggu", stamp(base.copy(showDay = true)))
        assertEquals("15:40:12", stamp(base.copy(showTime = true)))
        assertEquals("08:40:12", base.copy(showTime = true).lines(at, TimeZone.getTimeZone("UTC")).values.single().single())
        assertEquals("15:40:13", base.copy(showTime = true).lines(at + 1000, zone).values.single().single())
    }

    @Test fun positionsAndSameCorner() {
        for (corner in OsdCorner.entries) {
            val c = OsdConfig(showName = true, name = "Rumah", showDay = true, showDate = true,
                showTime = true, nameCorner = corner, clockCorner = corner)
            assertEquals(mapOf(corner to listOf("Rumah", "Minggu 27-12-2026 15:40:12")), c.lines(at, zone))
        }
        val c = OsdConfig(showName = true, showTime = true, nameCorner = OsdCorner.BOTTOM_RIGHT,
            clockCorner = OsdCorner.TOP_LEFT)
        assertEquals(setOf(OsdCorner.BOTTOM_RIGHT, OsdCorner.TOP_LEFT), c.lines(at, zone).keys)
    }

    @Test fun visibleBoundsRemainInsideTextureForEveryOrientationAndFit() {
        for (rotation in listOf(0, 90, 180, 270)) for (portrait in listOf(false, true))
            for (fill in listOf(false, true)) {
                val sourcePortrait = isCameraPortrait(rotation)
                val sw = if (sourcePortrait) 720 else 1280
                val sh = if (sourcePortrait) 1280 else 720
                val ow = if (portrait) 720 else 1280
                val oh = if (portrait) 1280 else 720
                val g = OsdGeometry(ow, oh, cameraViewport(sw, sh, ow, oh, fill))
                assertTrue(g.left < g.right && g.top < g.bottom)
                if (fill) {
                    assertEquals(0f, g.left, 0.01f); assertEquals(ow.toFloat(), g.right, 0.01f)
                    assertEquals(0f, g.top, 0.01f); assertEquals(oh.toFloat(), g.bottom, 0.01f)
                }
                assertTrue(g.textureX(g.left, ow) >= -0.01f)
                assertTrue(g.textureX(g.right, ow) <= ow + 0.01f)
                assertTrue(g.textureY(g.top, oh) >= -0.01f)
                assertTrue(g.textureY(g.bottom, oh) <= oh + 0.01f)
                for (corner in OsdCorner.entries) {
                    val x = if (corner.right) g.right - 10 else g.left + 10
                    val y = if (corner.bottom) g.bottom - 10 else g.top + 10
                    assertTrue(g.textureX(x, ow) in 0f..ow.toFloat())
                    assertTrue(g.textureY(y, oh) in 0f..oh.toFloat())
                }
            }
    }

    @Test fun connectionCopyPreservesOsdAndFraming() {
        val c = StreamConfig(server = "rtmp://example.com:1936", path = "live/mobile-01",
            username = "user", password = "pass", osd = OsdConfig(showTime = true))
        val next = c.copy(rotationOffset = 90, fillFrame = false)
        assertEquals(c.endpoint(), next.endpoint())
        assertEquals(c.osd, next.osd)
    }
}
