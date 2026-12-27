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
    val credentialsUnavailable: Boolean = false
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

enum class Phase { IDLE, PREVIEW, CONNECTING, LIVE, RETRYING, ERROR }
data class StreamStatus(
    val phase: Phase = Phase.IDLE,
    val message: String = "Siap",
    val elapsedSeconds: Long = 0,
    val bitrateBps: Long = 0,
    val totalBytes: Long = 0,
    val retryCount: Int = 0
) {
    val active: Boolean get() = phase in setOf(Phase.CONNECTING, Phase.LIVE, Phase.RETRYING)
}
