package app.mymusic.converter

import app.mymusic.USER_AGENT
import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Keeps yt-dlp current, because YouTube changes often and old versions stop working.
 *
 * Replaces the library's own updater, which doesn't check what it downloaded and deletes the
 * working copy first. The checksum comes from the same GitHub release, so it catches damaged
 * downloads; trust in the release itself rests on HTTPS and the yt-dlp project.
 */
class EngineUpdater(context: Context) {
    private val prefs = context.getSharedPreferences("engine", Context.MODE_PRIVATE)
    private val engine = File(context.noBackupFilesDir, "${YoutubeDL.baseName}/${YoutubeDL.ytdlpDirName}/${YoutubeDL.ytdlpBin}")

    fun isDue(now: Long = System.currentTimeMillis()): Boolean =
        now - prefs.getLong(LAST_CHECK, 0) !in 0..CHECK_INTERVAL

    /** Avoids asking GitHub again for every failing song in a playlist. */
    fun justChecked(now: Long = System.currentTimeMillis()): Boolean =
        now - prefs.getLong(LAST_CHECK, 0) in 0..TimeUnit.MINUTES.toMillis(30)

    fun neverUpdated(): Boolean = !prefs.contains(LAST_CHECK)

    /** Returns true if a different version was installed. */
    @Throws(IOException::class)
    fun update(): Boolean {
        val expected = checksumFor(YoutubeDL.ytdlpBin, open("SHA2-256SUMS") { it.readBytes().decodeToString() })
            ?: throw IOException("yt-dlp release has no checksum")
        val changed = !engine.exists() || sha256(engine) != expected
        if (changed) {
            val download = File(engine.parentFile, "yt-dlp.download")
            try {
                open("yt-dlp") { input -> download.outputStream().use(input::copyTo) }
                if (sha256(download) != expected) throw IOException("yt-dlp checksum mismatch")
                Files.move(download.toPath(), engine.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } finally {
                download.delete()
            }
        }
        prefs.edit().putLong(LAST_CHECK, System.currentTimeMillis()).apply()
        return changed
    }

    private fun <T> open(asset: String, read: (java.io.InputStream) -> T): T {
        val connection = URL("$RELEASE/$asset").openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("User-Agent", USER_AGENT)
        try {
            if (connection.responseCode != 200) throw IOException("GitHub answered ${connection.responseCode}")
            return connection.inputStream.use(read)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val RELEASE = "https://github.com/yt-dlp/yt-dlp/releases/latest/download"
        private const val LAST_CHECK = "last_check"
        private val CHECK_INTERVAL = TimeUnit.DAYS.toMillis(3)

        internal fun checksumFor(name: String, sums: String): String? =
            sums.lineSequence()
                .map { it.trim().split(Regex("\\s+")) }
                .firstOrNull { it.size == 2 && it[1].removePrefix("*") == name }
                ?.first()?.lowercase()

        internal fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
