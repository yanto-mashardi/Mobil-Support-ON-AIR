package id.onair.mobile

import java.net.URI
import java.net.URLEncoder

enum class Resolution(val width: Int, val height: Int, val text: String) {
    SD(640, 480, "480p"), HD(1280, 720, "720p"), FHD(1920, 1080, "1080p")
}

data class StreamConfig(
    val server: String = "",
    val path: String = "live/mobile-01",
    val username: String = "",
    val password: String = "",
    val resolution: Resolution = Resolution.HD,
    val fps: Int = 25,
    val bitrateKbps: Int = 1500,
    val front: Boolean = false,
    val audio: Boolean = true,
    val reconnect: Boolean = true,
    val portrait: Boolean = false,
    val credentialsUnavailable: Boolean = false,
    val fillFrame: Boolean = true,
    val rotationOffset: Int = 0,
    val osd: OsdConfig = OsdConfig()
) {
    fun validationError(): String? {
        if (credentialsUnavailable && (username.isBlank() || password.isBlank())) return "Isi kembali username dan password; penyimpanan lama tidak dapat dibaca."
        val uri = runCatching { URI(server.trim()) }.getOrNull()
        if (uri == null || uri.scheme !in listOf("rtmp", "rtmps") ||
            uri.host.isNullOrBlank() || uri.userInfo != null || uri.query != null || uri.fragment != null ||
            uri.path !in listOf("", "/") ||
            (uri.port != -1 && uri.port !in 1..65535)) return "Isi alamat server RTMP/RTMPS tanpa path atau kredensial."
        if (!Regex("[A-Za-z0-9_-]+(/[A-Za-z0-9_-]+)+").matches(path.trim()))
            return "Path harus terdiri dari aplikasi dan stream, misalnya live/mobile-01."
        if (username.isBlank() != password.isBlank()) return "Isi username dan password secara lengkap."
        if (username.any { !it.isLetterOrDigit() && it !in "_-" } ||
            password.any { !it.isLetterOrDigit() && it !in "_-" })
            return "Gunakan kredensial alfanumerik, garis bawah, atau tanda minus."
        if (rotationOffset !in listOf(0, 90, 180, 270)) return "Koreksi rotasi tidak valid."
        if (fps !in listOf(15, 25, 30, 60)) return "Pilihan FPS tidak valid."
        if (bitrateKbps !in 500..4000) return "Bitrate harus 500–4000 kbps."
        return null
    }
    fun endpoint(): String {
        require(validationError() == null)
        val base = server.trim().trimEnd('/') + "/" + path.trim()
        return if (username.isBlank()) base else base + "?user=" +
            URLEncoder.encode(username, "UTF-8") + "&pass=" + URLEncoder.encode(password, "UTF-8")
    }
    val previewRatio: Float get() = if (portrait) resolution.height.toFloat() / resolution.width
        else resolution.width.toFloat() / resolution.height
    // Never include credentials or endpoint in logs.
    override fun toString(): String = "StreamConfig(${resolution.text}, ${fps}fps, ${bitrateKbps}kbps, audio=${audio})"
}

fun reconnectDelayMs(attempt: Int): Long = when (attempt.coerceAtLeast(0)) {
    0 -> 2_000L
    1 -> 5_000L
    2 -> 10_000L
    3 -> 20_000L
    else -> 30_000L
}

const val MAX_CONNECT_FAILURES = 3

fun shouldRetry(failureStreak: Int, publishedOnce: Boolean): Boolean =
    publishedOnce || failureStreak < MAX_CONNECT_FAILURES

fun isAuthFailure(reason: String): Boolean = listOf("auth", "unauthorized", "forbidden", "badname", "malformed", "denied").any { it in reason.lowercase() }

// RootEncoder uses physical orientation for its GL viewport, independent of encoder dimensions.
// Ignore flat/ambiguous positions instead of flipping repeatedly near quadrant boundaries.
fun cameraRotation(rawDegrees: Int, previous: Int): Int {
    if (rawDegrees !in 0..359) return previous
    val candidate = ((rawDegrees + 45) / 90 * 90) % 360
    val delta = kotlin.math.abs(rawDegrees - candidate)
    return if (minOf(delta, 360 - delta) <= 30) candidate else previous
}

fun isCameraPortrait(rotation: Int) = rotation == 0 || rotation == 180

data class FrameViewport(val x: Int, val y: Int, val width: Int, val height: Int)

/** Map upright source into a fixed-size output. Fill crops centrally; Fit letterboxes.
 * Use the same geometry for preview and encoder, preserving source aspect ratio. */
fun cameraViewport(sourceWidth: Int, sourceHeight: Int, targetWidth: Int, targetHeight: Int,
                   fill: Boolean): FrameViewport {
    require(minOf(sourceWidth, sourceHeight, targetWidth, targetHeight) > 0)
    val sx = targetWidth.toDouble() / sourceWidth
    val sy = targetHeight.toDouble() / sourceHeight
    val scale = if (fill) maxOf(sx, sy) else minOf(sx, sy)
    val width = if (fill) kotlin.math.ceil(sourceWidth * scale).toInt().coerceAtLeast(targetWidth)
                else kotlin.math.floor(sourceWidth * scale).toInt().coerceIn(1, targetWidth)
    val height = if (fill) kotlin.math.ceil(sourceHeight * scale).toInt().coerceAtLeast(targetHeight)
                 else kotlin.math.floor(sourceHeight * scale).toInt().coerceIn(1, targetHeight)
    return FrameViewport((targetWidth - width) / 2, (targetHeight - height) / 2, width, height)
}

fun startingBitrate(maxBps: Int): Int = minOf(maxBps, 1_000_000)
fun reduceBitrate(currentBps: Int, maxBps: Int): Int =
    (currentBps * 3 / 4).coerceIn(minOf(500_000, maxBps), maxBps)
fun recoverBitrate(currentBps: Int, maxBps: Int): Int =
    (currentBps + 100_000).coerceAtMost(maxBps)

fun connectionFailureSummary(reason: String): String {
    val message = reason.lowercase()
    return when {
        "timeout" in message || "timed out" in message -> "Waktu tunggu jaringan habis"
        "broken pipe" in message || "reset" in message || "eof" in message -> "Sambungan TCP terputus"
        "refused" in message -> "Koneksi ditolak server"
        "no response" in message -> "Server tidak merespons"
        "send packet" in message -> "Pengiriman paket gagal"
        "handshake" in message -> "Handshake RTMP gagal"
        else -> "Koneksi RTMP terputus"
    }
}

enum class Phase { IDLE, PREVIEW, CONNECTING, LIVE, RETRYING, ERROR }
data class StreamStatus(
    val phase: Phase = Phase.IDLE,
    val message: String = "Siap",
    val elapsedSeconds: Long = 0,
    val bitrateBps: Long = 0,
    val totalBytes: Long = 0,
    val retryCount: Int = 0,
    val lastFailure: String = "",
    val targetBitrateKbps: Int = 0,
    val queuePercent: Int = 0
) {
    val active: Boolean get() = phase in setOf(Phase.CONNECTING, Phase.LIVE, Phase.RETRYING)
}
