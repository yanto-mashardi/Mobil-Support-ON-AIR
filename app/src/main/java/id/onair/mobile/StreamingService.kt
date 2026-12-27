package id.onair.mobile

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.*
import android.view.Surface
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.pedro.common.ConnectChecker
import com.pedro.common.AudioCodec
import com.pedro.common.VideoCodec
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.audio.NoAudioSource
import com.pedro.encoder.input.sources.video.Camera2Source
import com.pedro.encoder.utils.gl.AspectRatioMode
import com.pedro.library.generic.GenericStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One owner of camera, encoder and RTMP socket. All mutations run on the main thread. */
class StreamingService : Service() {
    inner class LocalBinder : Binder() { val service get() = this@StreamingService }
    private val binder = LocalBinder()
    private val handler = Handler(Looper.getMainLooper())
    private val mutableState = MutableStateFlow(StreamStatus())
    val state = mutableState.asStateFlow()
    private val mutableScreenAwake = MutableStateFlow(true)
    val screenAwake = mutableScreenAwake.asStateFlow()

    fun setScreenAwake(awake: Boolean) {
        if (state.value.active) mutableScreenAwake.value = awake
    }
    private var engine: GenericStream? = null
    private var config: StreamConfig? = null
    private var pending: StreamConfig? = null
    private var generation = 0L
    private var wanted = false
    private var retryTask: Runnable? = null
    private var retryCount = 0
    private var failureStreak = 0
    private var publishedOnce = false
    private var started = 0L
    private var lastActivity = 0L
    private var handshake = false
    private var lastVideoFrames = 0L
    private var firstVideoAt = 0L
    private var lastRawBytes = 0L
    private var accumulated = 0L
    private var actualBps = 0L
    private var foreground = false
    private var previewSurface: Surface? = null
    private var previewWidth = 0
    private var previewHeight = 0
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "ON-AIR streaming", NotificationManager.IMPORTANCE_LOW)
        )
        handler.post(ticker)
    }
    override fun onBind(intent: Intent?): IBinder = binder
    override fun onUnbind(intent: Intent?): Boolean {
        detachPreview()
        if (!wanted && pending == null) releaseEngine()
        return false
    }

    fun attachPreview(surface: Surface, width: Int, height: Int) {
        if (previewSurface !== surface) detachPreview()
        previewSurface = surface
        previewWidth = width
        previewHeight = height
        runCatching { attachIfPossible() }.onFailure {
            if (!wanted) report(Phase.ERROR, "Pratinjau gagal. Periksa kamera.")
        }
    }
    fun detachPreview() {
        engine?.let { if (it.isOnPreview) runCatching { it.stopPreview() } }
        previewSurface = null
        if (!wanted && pending == null) {
            releaseEngine()
            if (state.value.phase == Phase.PREVIEW) report(Phase.IDLE, "Siap")
        }
    }

    private fun attachIfPossible() {
        val e = engine ?: return
        val s = previewSurface ?: return
        if (s.isValid && previewWidth > 0 && previewHeight > 0) {
            if (e.isOnPreview) e.getGlInterface().setPreviewResolution(previewWidth, previewHeight)
            else e.startPreview(s, previewWidth, previewHeight)
        }
    }

    fun preview(c: StreamConfig) {
        if (wanted || pending != null) return
        releaseEngine()
        try {
            // Preview is video only; microphone is opened only by Start.
            createEngine(c.copy(audio = false))
            attachIfPossible()
            report(Phase.PREVIEW, "Pratinjau kamera")
        } catch (_: Exception) {
            releaseEngine()
            report(Phase.ERROR, "Kamera/resolusi tidak didukung. Coba 720p atau 480p.")
        }
    }

    fun requestStart(c: StreamConfig) {
        if (wanted || pending != null) return
        c.validationError()?.let { report(Phase.ERROR, it); return }
        pending = c
        mutableScreenAwake.value = true
        report(Phase.CONNECTING, "Menyiapkan encoder…")
        try {
            ContextCompat.startForegroundService(this, Intent(this, StreamingService::class.java).setAction(START))
        } catch (_: Exception) {
            pending = null
            report(Phase.ERROR, "Tidak dapat memulai layanan. Buka aplikasi dan periksa izin.")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            STOP -> stopSession()
            START -> {
                val c = pending
                pending = null
                if (c == null) { if (!wanted) stopSelf(); return START_NOT_STICKY }
                try {
                    val types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
                        (if (c.audio) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
                    ServiceCompat.startForeground(this, NOTIFICATION, notification(), types)
                    foreground = true
                    wakeLock = getSystemService(PowerManager::class.java)
                        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ON-AIR:Streaming")
                        .apply { setReferenceCounted(false); acquire() }
                    wanted = true
                    config = c
                    started = SystemClock.elapsedRealtime()
                    retryCount = 0
                    failureStreak = 0
                    publishedOnce = false
                    accumulated = 0
                    startAttempt()
                } catch (_: Exception) {
                    finish(Phase.ERROR, "Izin layanan kamera/mikrofon belum tersedia.")
                }
            }
            else -> if (!wanted) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun createEngine(c: StreamConfig) {
        val token = ++generation
        val camera = Camera2Source(this)
        if (c.front) camera.switchCamera()
        val audio = if (c.audio) MicrophoneSource() else NoAudioSource()
        val e = GenericStream(this, callback(token), camera, audio)
        engine = e
        e.setVideoCodec(VideoCodec.H264)
        e.setAudioCodec(AudioCodec.AAC)
        check(e.prepareVideo(c.resolution.width, c.resolution.height, c.bitrateKbps * 1000,
            c.fps, 2, if (c.portrait) 90 else 0))
        e.getGlInterface().setAspectRatioMode(AspectRatioMode.Adjust)
        e.getGlInterface().setIsPortrait(c.portrait)
        e.getGlInterface().setCameraOrientation(if (c.portrait) 0 else 270)
        check(e.prepareAudio(44100, false, 128_000))
        e.getStreamClient().setLogs(false)
        e.getStreamClient().setSocketTimeout(20_000)
    }

    private fun startAttempt() {
        if (!wanted) return
        val c = config ?: return
        releaseEngine()
        actualBps = 0
        lastRawBytes = 0
        lastActivity = SystemClock.elapsedRealtime()
        handshake = false
        lastVideoFrames = 0L
        firstVideoAt = 0L
        report(Phase.CONNECTING, "Menghubungkan ke server…")
        try {
            createEngine(c)
            attachIfPossible()
            engine!!.startStream(c.endpoint())
        } catch (_: Exception) {
            finish(Phase.ERROR, "Encoder/kamera/mikrofon gagal. Turunkan resolusi atau periksa izin.")
        }
    }

    private fun callback(token: Long) = object : ConnectChecker {
        private fun post(action: () -> Unit) {
            handler.post { if (wanted && generation == token) action() }
        }
        override fun onConnectionStarted(url: String) = post {
            report(Phase.CONNECTING, "Menghubungkan ke server…")
        }
        override fun onConnectionSuccess() = post {
            lastActivity = SystemClock.elapsedRealtime()
            handshake = true
            report(Phase.CONNECTING, "Handshake berhasil; menunggu pengiriman video…")
        }
        override fun onConnectionFailed(reason: String) = post {
            // RootEncoder may include endpoints in error strings; never surface/log raw reason.
            if (isAuthFailure(reason))
                finish(Phase.ERROR, "Server menolak autentikasi atau path. Periksa pengaturan.")
            else scheduleRetry()
        }
        override fun onDisconnect() = post { scheduleRetry() }
        override fun onAuthError() = post { finish(Phase.ERROR, "Autentikasi RTMP ditolak.") }
        override fun onAuthSuccess() = Unit
        override fun onNewBitrate(bitrate: Long) = post { actualBps = bitrate.coerceAtLeast(0) }
    }

    private fun scheduleRetry() {
        if (!wanted || retryTask != null) return
        if (config?.reconnect != true) {
            finish(Phase.ERROR, "Koneksi terputus. Tekan Hubungkan untuk mencoba kembali.")
            return
        }
        if (!shouldRetry(++failureStreak, publishedOnce)) {
            finish(Phase.ERROR, "Tiga percobaan gagal. Periksa server, path, username/password dan apakah path sudah digunakan.")
            return
        }
        releaseEngine()
        actualBps = 0
        lastRawBytes = 0
        val delay = reconnectDelayMs(failureStreak - 1)
        retryCount++
        report(Phase.RETRYING, "Koneksi terputus. Coba lagi dalam ${delay / 1000} detik.")
        val task = Runnable { retryTask = null; startAttempt() }
        retryTask = task
        handler.postDelayed(task, delay)
    }

    private fun collectBytes(): Long {
        val raw = runCatching { engine?.getStreamClient()?.getBytesSend() ?: 0L }.getOrDefault(0L)
        val inc = if (raw >= lastRawBytes) raw - lastRawBytes else raw.coerceAtLeast(0)
        accumulated += inc
        lastRawBytes = raw
        return inc
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (wanted) {
                collectBytes()
                val now = SystemClock.elapsedRealtime()
                val frames = runCatching { engine?.getStreamClient()?.getSentVideoFrames() ?: 0L }.getOrDefault(0L)
                if (handshake && frames > lastVideoFrames) {
                    publishedOnce = true
                    lastVideoFrames = frames
                    lastActivity = now
                    if (state.value.phase == Phase.CONNECTING) {
                        firstVideoAt = now
                        report(Phase.LIVE, "Video dikirim ke VPS; konfirmasi di dashboard.")
                    }
                    if (firstVideoAt > 0 && now - firstVideoAt >= 30_000) failureStreak = 0
                }
                val phase = state.value.phase
                if (phase in setOf(Phase.LIVE, Phase.CONNECTING) && now - lastActivity >= 35_000L) {
                    scheduleRetry()
                } else {
                    mutableState.value = state.value.copy(
                        elapsedSeconds = (now - started) / 1000,
                        bitrateBps = if (phase == Phase.LIVE) actualBps else 0,
                        totalBytes = accumulated, retryCount = retryCount
                    )
                }
            }
            handler.postDelayed(this, 1000)
        }
    }

    fun stopSession() = finish(Phase.IDLE, "Siaran dihentikan")

    private fun finish(phase: Phase, message: String) {
        wanted = false
        mutableScreenAwake.value = true
        pending = null
        retryTask?.let { handler.removeCallbacks(it) }
        retryTask = null
        releaseEngine()
        actualBps = 0
        config = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        if (foreground) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        foreground = false
        report(phase, message)
        stopSelf()
    }

    private fun releaseEngine() {
        ++generation
        collectBytes()
        val current = engine
        engine = null
        lastRawBytes = 0
        runCatching { current?.release() }
    }

    private fun report(phase: Phase, message: String) {
        mutableState.value = StreamStatus(phase, message,
            if (started > 0L) (SystemClock.elapsedRealtime() - started) / 1000 else 0,
            if (phase == Phase.LIVE) actualBps else 0,
            accumulated, retryCount)
        if (foreground) getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification())
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, StreamingService::class.java).setAction(STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_onair)
            .setContentTitle("ON-AIR Mobile")
            .setContentText(state.value.message)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "STOP", stop)
            .build()
    }

    override fun onDestroy() {
        wanted = false
        mutableScreenAwake.value = true
        pending = null
        handler.removeCallbacksAndMessages(null)
        releaseEngine()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        config = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "onair_live"
        private const val NOTIFICATION = 1001
        private const val START = "id.onair.mobile.START"
        private const val STOP = "id.onair.mobile.STOP"
    }
}
