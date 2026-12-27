package id.onair.mobile

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.catch
import java.io.IOException

private val Context.streamSettings by preferencesDataStore("onair_settings")
class SettingsStore(private val context: Context) {
    private val server = stringPreferencesKey("server")
    private val credentials = stringPreferencesKey("rtmp_credentials_encrypted_v1")
    private val path = stringPreferencesKey("path")
    private val resolution = stringPreferencesKey("resolution")
    private val fps = intPreferencesKey("fps")
    private val bitrate = intPreferencesKey("bitrate_kbps")
    private val front = booleanPreferencesKey("front")
    private val audio = booleanPreferencesKey("audio")
    private val retry = booleanPreferencesKey("retry")
    private val portrait = booleanPreferencesKey("portrait")
    private val fillFrame = booleanPreferencesKey("fill_frame")
    private val rotationOffset = intPreferencesKey("rotation_offset")
    private val osdName = stringPreferencesKey("osd_name")
    private val osdShowName = booleanPreferencesKey("osd_show_name")
    private val osdShowDate = booleanPreferencesKey("osd_show_date")
    private val osdShowDay = booleanPreferencesKey("osd_show_day")
    private val osdShowTime = booleanPreferencesKey("osd_show_time")
    private val osdNameCorner = stringPreferencesKey("osd_name_corner")
    private val osdClockCorner = stringPreferencesKey("osd_clock_corner")
    private val osdSize = intPreferencesKey("osd_size")
    private val osdColor = stringPreferencesKey("osd_color")
    private val osdShadow = booleanPreferencesKey("osd_shadow")
    private val osdDateFormat = stringPreferencesKey("osd_date_format")

    private fun readOsd(p: Preferences): OsdConfig = OsdConfig(
        name = (p[osdName] ?: "ON-AIR Mobile").take(OSD_MAX_NAME),
        showName = p[osdShowName] ?: false,
        showDate = p[osdShowDate] ?: false,
        showDay = p[osdShowDay] ?: false,
        showTime = p[osdShowTime] ?: false,
        nameCorner = OsdCorner.entries.firstOrNull { it.name == p[osdNameCorner] } ?: OsdCorner.BOTTOM_LEFT,
        clockCorner = OsdCorner.entries.firstOrNull { it.name == p[osdClockCorner] } ?: OsdCorner.TOP_LEFT,
        size = p[osdSize]?.takeIf { it in OSD_SIZES } ?: 28,
        color = OsdColor.entries.firstOrNull { it.name == p[osdColor] } ?: OsdColor.WHITE,
        shadow = p[osdShadow] ?: true,
        dateFormat = OsdDateFormat.entries.firstOrNull { it.name == p[osdDateFormat] } ?: OsdDateFormat.DMY
    )

    private fun writeOsd(p: MutablePreferences, osd: OsdConfig) {
        p[osdName] = osd.name.take(OSD_MAX_NAME)
        p[osdShowName] = osd.showName
        p[osdShowDate] = osd.showDate
        p[osdShowDay] = osd.showDay
        p[osdShowTime] = osd.showTime
        p[osdNameCorner] = osd.nameCorner.name
        p[osdClockCorner] = osd.clockCorner.name
        p[osdSize] = osd.size
        p[osdColor] = osd.color.name
        p[osdShadow] = osd.shadow
        p[osdDateFormat] = osd.dateFormat.name
    }

    suspend fun saveOsd(osd: OsdConfig) {
        context.streamSettings.edit { writeOsd(it, osd) }
    }

    val settings: Flow<StreamConfig> = context.streamSettings.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { p ->
            val encrypted = p[credentials]
            val login = encrypted?.let { runCatching { CredentialVault.decrypt(it) }.getOrNull() }
            StreamConfig(
                username = login?.first ?: "",
                password = login?.second ?: "",
                credentialsUnavailable = encrypted != null && login == null,
                server = p[server] ?: "",
                path = p[path] ?: "live/mobile-01",
                resolution = Resolution.entries.firstOrNull { it.name == p[resolution] } ?: Resolution.HD,
                fps = p[fps] ?: 25,
                bitrateKbps = p[bitrate] ?: 1500,
                front = p[front] ?: false,
                audio = p[audio] ?: true,
                reconnect = p[retry] ?: true,
                portrait = p[portrait] ?: false,
                fillFrame = p[fillFrame] ?: true,
                rotationOffset = (p[rotationOffset] ?: 0).takeIf { it in listOf(0, 90, 180, 270) } ?: 0,
                osd = readOsd(p)
            )
        }
    suspend fun saveFraming(fill: Boolean, offset: Int) {
        require(offset in listOf(0, 90, 180, 270))
        context.streamSettings.edit { p ->
            p[fillFrame] = fill
            p[rotationOffset] = offset
        }
    }
    suspend fun save(c: StreamConfig) {
        require(c.validationError() == null)
        context.streamSettings.edit { p ->
            p[server] = c.server.trim().trimEnd('/')
            p[path] = c.path.trim()
            if (c.username.isBlank()) p.remove(credentials)
            else p[credentials] = CredentialVault.encrypt(c.username, c.password)
            p[resolution] = c.resolution.name
            p[fps] = c.fps
            p[bitrate] = c.bitrateKbps
            p[front] = c.front
            p[audio] = c.audio
            p[retry] = c.reconnect
            p[portrait] = c.portrait
            p[fillFrame] = c.fillFrame
            p[rotationOffset] = c.rotationOffset
            writeOsd(p, c.osd)
        }
    }
}
