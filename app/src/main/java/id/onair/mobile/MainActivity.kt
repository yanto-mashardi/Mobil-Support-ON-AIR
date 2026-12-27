package id.onair.mobile

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Build
import android.os.IBinder
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.util.Locale

private val Ink = Color(0xFF101820)
private val Panel = Color(0xFF1D2A36)
private val Accent = Color(0xFFFF545E)
private val Light = Color(0xFFE9EEF2)

class MainActivity : ComponentActivity() {
    private var service by mutableStateOf<StreamingService?>(null)
    private var holder: SurfaceHolder? = null
    private var bound = false
    private var nextAction: (() -> Unit)? = null
    private var permissionFeedback by mutableStateOf("")
    private lateinit var settings: SettingsStore
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val blocked = result.filter { (permission, granted) -> !granted && permission != Manifest.permission.POST_NOTIFICATIONS }
        if (blocked.isEmpty()) {
            permissionFeedback = ""
            nextAction?.invoke()
        } else {
            permissionFeedback = "Izin kamera atau mikrofon dibutuhkan. Aktifkan melalui Pengaturan aplikasi."
        }
        nextAction = null
    }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as? StreamingService.LocalBinder)?.service
            connectSurface()
        }
        override fun onServiceDisconnected(name: ComponentName?) { service = null }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsStore(applicationContext)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Accent, onPrimary = Color.White, background = Ink, surface = Panel,
                onBackground = Light, onSurface = Light
            )) { Screen() }
        }
    }

    override fun onStart() {
        super.onStart()
        bound = bindService(Intent(this, StreamingService::class.java), connection, BIND_AUTO_CREATE)
    }

    override fun onStop() {
        service?.detachPreview()
        if (bound) unbindService(connection)
        bound = false
        service = null
        super.onStop()
    }

    private fun connectSurface() {
        holder?.let { h ->
            if (h.surface.isValid) service?.attachPreview(h.surface, h.surfaceFrame.width(), h.surfaceFrame.height())
        }
    }

    private fun withPermissions(audio: Boolean, forStream: Boolean, action: () -> Unit) {
        val required = mutableListOf(Manifest.permission.CAMERA)
        if (audio) required += Manifest.permission.RECORD_AUDIO
        if (forStream && Build.VERSION.SDK_INT >= 33) required += Manifest.permission.POST_NOTIFICATIONS
        val missing = required.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) action()
        else {
            nextAction = action
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    @Composable
    private fun Screen() {
        val saved by settings.settings.collectAsStateWithLifecycle(initialValue = null)
        var draft by remember { mutableStateOf(StreamConfig()) }
        var loaded by remember { mutableStateOf(false) }
        var reveal by remember { mutableStateOf(false) }
        var feedback by remember { mutableStateOf("") }
        var expanded by remember { mutableStateOf(true) }
        var saving by remember { mutableStateOf(false) }
        var osdExpanded by remember { mutableStateOf(false) }
        LaunchedEffect(saved) {
            if (!loaded && saved != null) {
                draft = saved!!
                expanded = draft.validationError() != null || draft.username.isBlank()
                if (draft.credentialsUnavailable) feedback = "Kredensial lama tidak dapat dibaca. Isi kembali sekali."
                loaded = true
            }
        }
        val runningService = service
        val status = if (runningService != null) runningService.state.collectAsStateWithLifecycle().value else StreamStatus()
        val screenAwake = if (runningService != null) runningService.screenAwake.collectAsStateWithLifecycle().value else true
        val dimmed = status.active && !screenAwake
        val keepAwake = status.active && screenAwake
        DisposableEffect(keepAwake, dimmed) {
            val originalBrightness = window.attributes.screenBrightness
            if (keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (dimmed) window.attributes = window.attributes.apply { screenBrightness = 0.01f }
            onDispose {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                window.attributes = window.attributes.apply { screenBrightness = originalBrightness }
            }
        }
        BackHandler(enabled = dimmed) { runningService?.setScreenAwake(true) }

        var checkingUpdate by remember { mutableStateOf(false) }
        var updateResult by remember { mutableStateOf<UpdateResult?>(null) }
        val installedVersion = remember {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "0.0.0"
        }
        val locked = status.active || !loaded || saving
        val scroll = rememberScrollState()

        if (dimmed) {
            Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Text("ON-AIR • ${if (status.phase == Phase.LIVE) "MENGIRIM" else status.phase.name}",
                        color = Light, fontWeight = FontWeight.Bold)
                    Text(formatDuration(status.elapsedSeconds), color = Light)
                    Spacer(Modifier.height(20.dp))
                    Text("Layar redup • Siaran tetap berjalan", color = Light)
                    Text("Layar mati mengikuti timeout HP, atau tekan tombol daya untuk mematikan sekarang.",
                        color = Color(0xFF9EADB9), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { runningService?.setScreenAwake(true) },
                        modifier = Modifier.fillMaxWidth()) { Text("AKTIFKAN LAYAR") }
                    OutlinedButton(onClick = { runningService?.stopSession() },
                        modifier = Modifier.fillMaxWidth()) { Text("PUTUSKAN SIARAN") }
                }
            }
            return
        }
        Surface(color = Ink, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(scroll).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("ON-AIR", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                        Text("Mobile • RTMP encoder", color = Color(0xFF9EADB9))
                    }
                    val live = status.phase == Phase.LIVE
                    Surface(color = if (live) Color(0xFFB72135) else Panel, shape = MaterialTheme.shapes.small) {
                        Text(if (live) "MENGIRIM" else status.phase.name, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), fontWeight = FontWeight.Bold)
                    }
                }
                Card(colors = CardDefaults.cardColors(containerColor = Color.Black)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(draft.previewRatio),
                        contentAlignment = Alignment.Center) {
                        AndroidView(factory = { ctx ->
                            SurfaceView(ctx).apply {
                                holder.addCallback(object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(h: SurfaceHolder) {
                                        this@MainActivity.holder = h
                                        connectSurface()
                                    }
                                    override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) {
                                        this@MainActivity.holder = h
                                        service?.attachPreview(h.surface, width, height)
                                    }
                                    override fun surfaceDestroyed(h: SurfaceHolder) {
                                        if (this@MainActivity.holder === h) {
                                            service?.detachPreview()
                                            this@MainActivity.holder = null
                                        }
                                    }
                                })
                            }
                        }, modifier = Modifier.fillMaxSize())
                        if (status.phase in setOf(Phase.IDLE, Phase.ERROR)) {
                            Text("Kamera siap", color = Color.White)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat("DURASI", formatDuration(status.elapsedSeconds), Modifier.weight(1f))
                    Stat("BITRATE", "${status.bitrateBps / 1000} kbps", Modifier.weight(1f))
                    Stat("DATA", String.format(Locale.US, "%.1f MB", status.totalBytes / 1_000_000.0), Modifier.weight(1f))
                }
                Text(status.message, color = if (status.phase == Phase.ERROR) Accent else Light)
                if (status.retryCount > 0) Text("Percobaan ulang: ${status.retryCount}", color = Color(0xFF9EADB9))
                if (status.lastFailure.isNotBlank()) Text("Gangguan terakhir: ${status.lastFailure}", color = Accent)
                if (status.active && status.targetBitrateKbps > 0)
                    Text("Target video adaptif: ${status.targetBitrateKbps} kbps • Antrean: ${status.queuePercent}%", color = Color(0xFF9EADB9))
                if (status.active || status.phase == Phase.PREVIEW) {
                    fun applyFraming(fill: Boolean, offset: Int) {
                        draft = draft.copy(fillFrame = fill, rotationOffset = offset)
                        runningService?.setFraming(fill, offset)
                        lifecycleScope.launch {
                            try { settings.saveFraming(fill, offset) }
                            catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (_: Exception) { feedback = "Pengaturan bingkai tidak tersimpan." }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { applyFraming(draft.fillFrame, (draft.rotationOffset + 90) % 360) },
                            modifier = Modifier.weight(1f)) { Text("Putar +90°") }
                        OutlinedButton(onClick = { applyFraming(draft.fillFrame, 0) },
                            modifier = Modifier.weight(1f)) { Text("Reset rotasi") }
                    }
                    OutlinedButton(onClick = { applyFraming(!draft.fillFrame, draft.rotationOffset) },
                        modifier = Modifier.fillMaxWidth()) {
                        Text(if (draft.fillFrame) "Isi penuh • tanpa sisi hitam" else "Tampilkan utuh • boleh ada sisi hitam")
                    }
                }
                Button(
                    onClick = {
                        if (status.active) runningService?.stopSession()
                        else {
                            val snapshot = draft
                            snapshot.validationError()?.let { feedback = it; expanded = true; return@Button }
                            feedback = ""
                            withPermissions(snapshot.audio, true) {
                                saving = true
                                lifecycleScope.launch {
                                    try {
                                        settings.save(snapshot)
                                        feedback = "Pengaturan tersimpan."
                                        expanded = false
                                        reveal = false
                                        val currentService = service
                                        if (currentService != null) currentService.requestStart(snapshot)
                                        else feedback = "Layanan belum siap. Tekan Hubungkan kembali."
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        feedback = "Pengaturan gagal disimpan. Coba simpan kembali."
                                        expanded = true
                                    } finally { saving = false }
                                }
                            }
                        }
                    },
                    enabled = runningService != null && loaded && !saving,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = if (status.active) Color(0xFFBA273A) else Accent)
                ) { Text(if (status.active) "PUTUSKAN" else if (saving) "MENYIMPAN…" else "HUBUNGKAN", fontWeight = FontWeight.Bold) }
                if (status.active) {
                    OutlinedButton(onClick = { reveal = false; runningService?.setScreenAwake(false) },
                        modifier = Modifier.fillMaxWidth()) { Text("MATIKAN LAYAR / HEMAT BATERAI") }
                    Text("Layar tetap aktif selama siaran. Mode hemat meredupkan layar dan mengizinkan layar mati tanpa menghentikan streaming.",
                        style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EADB9))
                }
                OutlinedButton(
                    onClick = { val snapshot = draft; withPermissions(false, false) { service?.preview(snapshot) } },
                    enabled = runningService != null && !locked, modifier = Modifier.fillMaxWidth()
                ) { Text("Pratinjau kamera") }
                if (permissionFeedback.isNotEmpty()) Text(permissionFeedback, color = Accent)
                if (feedback.isNotEmpty()) Text(feedback)
                if (loaded && draft.validationError() == null && draft.username.isNotBlank())
                    Text("Profil: ${draft.path}", color = Color(0xFF9EADB9))
                HorizontalDivider(color = Color(0xFF344350))
                OutlinedButton(onClick = { expanded = !expanded; reveal = false }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (expanded) "Tutup pengaturan" else "Pengaturan siaran")
                }
                if (expanded) {
                OutlinedTextField(value = draft.server, onValueChange = { draft = draft.copy(server = it); feedback = "" },
                    enabled = !locked, label = { Text("Server VPS") }, placeholder = { Text("rtmp://IP-VPS:1936") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(value = draft.path, onValueChange = { draft = draft.copy(path = it); feedback = "" },
                    enabled = !locked, label = { Text("Path stream") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = draft.username, onValueChange = { draft = draft.copy(username = it); feedback = "" },
                    enabled = !locked, label = { Text("Username RTMP") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = draft.password, onValueChange = { draft = draft.copy(password = it); feedback = "" },
                    enabled = !locked, label = { Text("Password RTMP") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = { TextButton(onClick = { reveal = !reveal }) { Text(if (reveal) "Tutup" else "Lihat") } })
                Text("Login disimpan terenkripsi di HP. RTMP biasa tidak terenkripsi saat dikirim.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EADB9))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Choice("Resolusi", Resolution.entries.map { it.text }, draft.resolution.text, !locked, Modifier.weight(1f)) {
                        draft = draft.copy(resolution = Resolution.entries.first { r -> r.text == it })
                    }
                    Choice("FPS", listOf("15", "25", "30", "60"), draft.fps.toString(), !locked, Modifier.weight(1f)) {
                        draft = draft.copy(fps = it.toInt())
                    }
                }
                Choice("Batas bitrate video", listOf("500", "1000", "1500", "2000", "2500", "3000", "4000"), draft.bitrateKbps.toString(), !locked, Modifier.fillMaxWidth()) {
                    draft = draft.copy(bitrateKbps = it.toInt())
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Choice("Kamera", listOf("Belakang", "Depan"), if (draft.front) "Depan" else "Belakang", !locked, Modifier.weight(1f)) {
                        draft = draft.copy(front = it == "Depan")
                    }
                    Choice("Orientasi video", listOf("Landscape", "Portrait"), if (draft.portrait) "Portrait" else "Landscape", !locked, Modifier.weight(1f)) {
                        draft = draft.copy(portrait = it == "Portrait")
                    }
                }
                Choice("Bingkai video", listOf("Isi penuh", "Tampilkan utuh"), if (draft.fillFrame) "Isi penuh" else "Tampilkan utuh", !locked, Modifier.fillMaxWidth()) {
                    draft = draft.copy(fillFrame = it == "Isi penuh")
                    runningService?.setFraming(draft.fillFrame, draft.rotationOffset)
                }
                Text("Rotasi mengikuti posisi fisik HP. Isi penuh memotong bagian tepi jika posisi HP berbeda dari format output. Landscape dengan HP mendatar menampilkan bidang lebih luas.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EADB9))
                Toggle("Mikrofon", "AAC mono • 128 kbps; input mengikuti rute Android", draft.audio, !locked) { draft = draft.copy(audio = it) }
                Toggle("Automatic reconnect", "Setelah video mulai dikirim, gangguan jaringan dicoba ulang otomatis. Penolakan autentikasi menghentikan koneksi.", draft.reconnect, !locked) { draft = draft.copy(reconnect = it) }
                Text("H.264 • Keyframe 2 detik • Encoder perangkat", color = Color(0xFF9EADB9), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = {
                    val error = draft.validationError()
                    if (error != null) feedback = error else {
                        val snapshot = draft
                        saving = true
                        lifecycleScope.launch {
                            try {
                                settings.save(snapshot)
                                feedback = "Pengaturan tersimpan. Berikutnya cukup tekan Hubungkan."
                                expanded = false
                                reveal = false
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                feedback = "Pengaturan gagal disimpan. Coba lagi."
                            } finally { saving = false }
                        }
                    }
                }, enabled = !locked, modifier = Modifier.fillMaxWidth()) { Text("Simpan pengaturan") }
                }
                OutlinedButton(onClick = { osdExpanded = !osdExpanded }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (osdExpanded) "Tutup pengaturan OSD" else "Pengaturan OSD / nama dan waktu")
                }
                if (osdExpanded) {
                    Text("OSD video", style = MaterialTheme.typography.titleMedium)
                    Text("Nama dan waktu dicetak pada video yang dikirim ke VPS dan YouTube. Waktu mengikuti zona waktu HP.",
                        style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EADB9))
                    OsdSettings(draft.osd, !locked) { draft = draft.copy(osd = it) }
                    if (status.active) Text("Putuskan siaran untuk mengubah OSD.", color = Color(0xFF9EADB9))
                    OutlinedButton(onClick = {
                        val snapshot = draft
                        saving = true
                        lifecycleScope.launch {
                            try {
                                settings.saveOsd(snapshot.osd)
                                feedback = "OSD tersimpan. Gunakan pratinjau untuk memeriksa hasil."
                                if (status.phase == Phase.PREVIEW) service?.preview(snapshot)
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                feedback = "OSD gagal disimpan. Coba lagi."
                            } finally { saving = false }
                        }
                    }, enabled = !locked, modifier = Modifier.fillMaxWidth()) { Text("Simpan OSD") }
                }
                OutlinedButton(onClick = {
                    checkingUpdate = true
                    updateResult = null
                    lifecycleScope.launch {
                        try { updateResult = ReleaseChecker.check(installedVersion) }
                        finally { checkingUpdate = false }
                    }
                }, enabled = !checkingUpdate && !status.active, modifier = Modifier.fillMaxWidth()) {
                    Text(if (checkingUpdate) "Memeriksa…" else "Periksa pembaruan APK")
                }
                updateResult?.let { result ->
                    Text(result.message, color = Light)
                    result.releaseUrl?.let { url ->
                        Button(onClick = {
                            runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
                                .onFailure { updateResult = UpdateResult("Tidak dapat membuka browser. Buka GitHub Releases secara manual.") }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Unduh APK rilis") }
                    }
                }
                Text("v$installedVersion • Konfirmasi stream di dashboard VPS", color = Color(0xFF9EADB9), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(10.dp)) {
            Text(label, color = Color(0xFF9EADB9), style = MaterialTheme.typography.labelSmall)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun Choice(label: String, options: List<String>, selected: String, enabled: Boolean, modifier: Modifier, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier) {
        Text(label, color = Color(0xFF9EADB9), style = MaterialTheme.typography.labelMedium)
        Box {
            OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Text(selected, modifier = Modifier.weight(1f)); Text("▾")
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(text = { Text(option) }, onClick = { onSelect(option); expanded = false })
                }
            }
        }
    }
}

@Composable
private fun Toggle(label: String, detail: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(label, fontWeight = FontWeight.Medium)
            Text(detail, color = Color(0xFF9EADB9), style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, change, enabled = enabled)
    }
}
@Composable
private fun OsdSettings(osd: OsdConfig, enabled: Boolean, change: (OsdConfig) -> Unit) {
    Toggle("Nama kamera", "Teks identitas kamera", osd.showName, enabled) { change(osd.copy(showName = it)) }
    OutlinedTextField(value = osd.name, onValueChange = { change(osd.copy(name = it.take(OSD_MAX_NAME))) },
        enabled = enabled && osd.showName, label = { Text("Nama kamera") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    Choice("Posisi nama", OsdCorner.entries.map { it.label }, osd.nameCorner.label,
        enabled && osd.showName, Modifier.fillMaxWidth()) { label ->
        change(osd.copy(nameCorner = OsdCorner.entries.first { it.label == label }))
    }
    Toggle("Tanggal", "Tanggal lokal HP", osd.showDate, enabled) { change(osd.copy(showDate = it)) }
    Toggle("Hari", "Nama hari dalam bahasa Indonesia", osd.showDay, enabled) { change(osd.copy(showDay = it)) }
    Toggle("Jam", "24 jam, termasuk detik", osd.showTime, enabled) { change(osd.copy(showTime = it)) }
    Choice("Format tanggal", OsdDateFormat.entries.map { it.pattern }, osd.dateFormat.pattern,
        enabled && osd.showDate, Modifier.fillMaxWidth()) { pattern ->
        change(osd.copy(dateFormat = OsdDateFormat.entries.first { it.pattern == pattern }))
    }
    Choice("Posisi tanggal, hari, jam", OsdCorner.entries.map { it.label }, osd.clockCorner.label,
        enabled && (osd.showDate || osd.showDay || osd.showTime), Modifier.fillMaxWidth()) { label ->
        change(osd.copy(clockCorner = OsdCorner.entries.first { it.label == label }))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Choice("Ukuran teks", OSD_SIZES.map { it.toString() }, osd.size.toString(), enabled,
            Modifier.weight(1f)) { change(osd.copy(size = it.toInt())) }
        Choice("Warna teks", OsdColor.entries.map { it.label }, osd.color.label, enabled,
            Modifier.weight(1f)) { label -> change(osd.copy(color = OsdColor.entries.first { it.label == label })) }
    }
    Toggle("Bayangan teks", "Agar teks tetap terbaca pada latar terang atau gelap", osd.shadow, enabled) {
        change(osd.copy(shadow = it))
    }
}

private fun formatDuration(s: Long): String =
    String.format(Locale.US, "%02d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
