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
    private val path = stringPreferencesKey("path")
    private val resolution = stringPreferencesKey("resolution")
    private val fps = intPreferencesKey("fps")
    private val bitrate = intPreferencesKey("bitrate_kbps")
    private val front = booleanPreferencesKey("front")
    private val audio = booleanPreferencesKey("audio")
    private val retry = booleanPreferencesKey("retry")
    private val portrait = booleanPreferencesKey("portrait")
    val settings: Flow<StreamConfig> = context.streamSettings.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { p ->
            StreamConfig(
                server = p[server] ?: "",
                path = p[path] ?: "live/mobile-01",
                resolution = Resolution.entries.firstOrNull { it.name == p[resolution] } ?: Resolution.HD,
                fps = p[fps] ?: 25,
                bitrateKbps = p[bitrate] ?: 1500,
                front = p[front] ?: false,
                audio = p[audio] ?: true,
                reconnect = p[retry] ?: true,
                portrait = p[portrait] ?: false
            )
        }
    suspend fun save(c: StreamConfig) {
        context.streamSettings.edit { p ->
            if (c.validationError() == null) {
                p[server] = c.server.trim().trimEnd('/')
                p[path] = c.path.trim()
            }
            // Username and password are session-only.
            p[resolution] = c.resolution.name
            p[fps] = c.fps
            p[bitrate] = c.bitrateKbps
            p[front] = c.front
            p[audio] = c.audio
            p[retry] = c.reconnect
            p[portrait] = c.portrait
        }
    }
}
