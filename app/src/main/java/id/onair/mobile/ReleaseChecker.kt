package id.onair.mobile

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal data class UpdateResult(val message: String, val releaseUrl: String? = null)

internal fun versionParts(version: String): List<Int>? {
    val match = Regex("^v?([0-9]+)\\.([0-9]+)\\.([0-9]+)$").matchEntire(version) ?: return null
    return match.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
}

internal fun newerVersion(candidate: String, installed: String): Boolean? {
    val a = versionParts(candidate) ?: return null
    val b = versionParts(installed) ?: return null
    for (i in a.indices) if (a[i] != b[i]) return a[i] > b[i]
    return false
}

internal object ReleaseChecker {
    private const val REPO = "yanto-mashardi/Mobil-Support-ON-AIR"
    suspend fun check(installed: String): UpdateResult = withContext(Dispatchers.IO) {
        var opened: HttpURLConnection? = null
        try {
            val connection = URL("https://api.github.com/repos/$REPO/releases/latest")
                .openConnection() as HttpURLConnection
            opened = connection
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "ON-AIR-Mobile")
            when (connection.responseCode) {
                404 -> UpdateResult("Belum ada APK rilis resmi. Coba lagi setelah rilis diterbitkan.")
                200 -> {
                    val info = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                    val tag = info.optString("tag_name")
                    val newer = newerVersion(tag, installed)
                    val assets = info.optJSONArray("assets")
                    val officialApk = assets != null && (0 until assets.length()).any {
                        assets.optJSONObject(it)?.optString("name") == "ON-AIR-Mobile-$tag.apk"
                    }
                    when {
                        newer == null -> UpdateResult("Versi rilis tidak dikenali.")
                        !officialApk -> UpdateResult("Rilis tersedia, tetapi APK resmi belum tersedia.")
                        !newer -> UpdateResult("Aplikasi sudah versi terbaru ($installed).")
                        else -> UpdateResult("Pembaruan $tag tersedia.", "https://github.com/$REPO/releases/tag/$tag")
                    }
                }
                else -> UpdateResult("GitHub belum dapat diakses. Coba lagi nanti.")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            UpdateResult("Pemeriksaan gagal. Periksa internet dan coba lagi.")
        } finally { opened?.disconnect() }
    }
}
