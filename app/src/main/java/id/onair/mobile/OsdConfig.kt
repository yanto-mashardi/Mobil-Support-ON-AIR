package id.onair.mobile

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class OsdCorner(val label: String, val right: Boolean, val bottom: Boolean) {
    TOP_LEFT("Kiri atas", false, false), TOP_RIGHT("Kanan atas", true, false),
    BOTTOM_LEFT("Kiri bawah", false, true), BOTTOM_RIGHT("Kanan bawah", true, true)
}

enum class OsdColor(val label: String, val argb: Int) {
    WHITE("Putih", 0xFFFFFFFF.toInt()), YELLOW("Kuning", 0xFFFFFF00.toInt()),
    GREEN("Hijau", 0xFF32FF65.toInt()), RED("Merah", 0xFFFF4040.toInt()), BLACK("Hitam", 0xFF000000.toInt())
}
enum class OsdDateFormat(val pattern: String) {
    DMY("dd-MM-yyyy"), YMD("yyyy-MM-dd")
}

val OSD_SIZES = listOf(16, 20, 24, 28, 32, 36, 40, 48)
const val OSD_MAX_NAME = 48

data class OsdConfig(
    val showName: Boolean = false,
    val name: String = "ON-AIR Mobile",
    val showDate: Boolean = false,
    val showDay: Boolean = false,
    val showTime: Boolean = false,
    val nameCorner: OsdCorner = OsdCorner.BOTTOM_LEFT,
    val clockCorner: OsdCorner = OsdCorner.TOP_LEFT,
    val size: Int = 28,
    val color: OsdColor = OsdColor.WHITE,
    val shadow: Boolean = true,
    val dateFormat: OsdDateFormat = OsdDateFormat.DMY
) {
    val enabled: Boolean get() = showName || showDate || showDay || showTime

    /** Each corner stores lines in natural top-to-bottom order. */
    fun lines(now: Long, zone: TimeZone = TimeZone.getDefault()): Map<OsdCorner, List<String>> {
        val result = linkedMapOf<OsdCorner, MutableList<String>>()
        fun format(pattern: String): String =
            SimpleDateFormat(pattern, Locale("id", "ID")).apply { timeZone = zone }.format(Date(now))
        val title = name.trim().replace(Regex("[\\r\\n\\t]+"), " ").take(OSD_MAX_NAME)
        if (showName && title.isNotEmpty()) result.getOrPut(nameCorner) { mutableListOf() }.add(title)
        val stamp = listOfNotNull(
            if (showDay) format("EEEE") else null,
            if (showDate) format(dateFormat.pattern) else null,
            if (showTime) format("HH:mm:ss") else null
        ).joinToString(" ")
        if (stamp.isNotEmpty()) result.getOrPut(clockCorner) { mutableListOf() }.add(stamp)
        return result
    }
}

data class OsdGeometry(val outputWidth: Int, val outputHeight: Int, val viewport: FrameViewport) {
    /** Visible content bounds in output coordinates, with origin at top left. */
    val left: Float get() = maxOf(0, viewport.x).toFloat()
    val right: Float get() = minOf(outputWidth, viewport.x + viewport.width).toFloat()
    val top: Float get() = maxOf(0, outputHeight - viewport.y - viewport.height).toFloat()
    val bottom: Float get() = minOf(outputHeight, outputHeight - viewport.y).toFloat()
    /** Location of the texture's upper-left corner in output coordinates. */
    val textureTop: Float get() = (outputHeight - viewport.y - viewport.height).toFloat()
    fun textureX(x: Float, width: Int): Float = (x - viewport.x) * width / viewport.width
    fun textureY(y: Float, height: Int): Float = (y - textureTop) * height / viewport.height
}
