package id.onair.mobile

import java.net.URI

enum class Resolution(val width: Int, val height: Int, val text: String) {
    SD(640, 480, "480p"), HD(1280, 720, "720p"), FHD(1920, 1080, "1080p")
}

data class StreamConfig(
    val endpoint: String = "",
    val resolution: Resolution = Resolution.HD,
    val fps: Int = 25,
    val bitrateKbps: Int = 1500,
    val front: Boolean = false,
    val audio: Boolean = true,
    val reconnect: Boolean = true,
    val portrait: Boolean = false
) {
    fun validationError(): String? {
        val uri = runCatching { URI(endpoint.trim()) }.getOrNull()
        if (uri == null || uri.scheme !in listOf("rtmp", "rtmps") ||
            uri.host.isNullOrBlank() || uri.fragment != null ||
            uri.path.isNullOrBlank() || uri.path == "/" ||
            (uri.port != -1 && uri.port !in 1..65535)) return "Alamat RTMP/RTMPS harus berisi host dan path."
        if (fps !in listOf(15, 25, 30, 60)) return "Pilihan FPS tidak valid."
        if (bitrateKbps !in 500..4000) return "Bitrate harus 500–4000 kbps."
        return null
    }
    // URL can contain credentials in userinfo, query, or the path itself; never persist it.
    override fun toString(): String = "StreamConfig(${resolution.text}, ${fps}fps, ${bitrateKbps}kbps, audio=${audio})"
}

fun reconnectDelayMs(attempt: Int): Long = when (attempt.coerceAtLeast(0)) {
    0 -> 2_000L
    1 -> 5_000L
    2 -> 10_000L
    3 -> 20_000L
    else -> 30_000L
}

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
