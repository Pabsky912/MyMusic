package app.mymusic.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.mymusic.cloud.CloudSongReader
import app.mymusic.cloud.Clouds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** What's written inside the song file itself. */
class SongInfo(val artist: String?, val cover: ImageBitmap?, /** The same for songs that share a cover. */ val coverId: Int)

/** Reads covers and artists, and remembers small copies so scrolling stays smooth. */
class SongInfoReader(private val context: Context, private val clouds: Clouds) {
    private val cache = File(context.cacheDir, "covers")
    private val background = Dispatchers.IO.limitedParallelism(3)
    private val memory = object : LruCache<String, SongInfo>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: SongInfo) = 500 + (value.cover?.asAndroidBitmap()?.allocationByteCount ?: 0)
    }

    fun remembered(song: Song): SongInfo? = memory[keyOf(song)]

    suspend fun read(song: Song): SongInfo = remembered(song) ?: withContext(background) {
        val key = keyOf(song)
        (stored(key) ?: extract(song, key))?.also { memory.put(key, it) } ?: SongInfo(null, null, 0)
    }

    private fun stored(key: String): SongInfo? {
        val lines = try {
            File(cache, "$key.txt").takeIf { it.exists() }?.readText()?.split('\n', limit = 2) ?: return null
        } catch (_: IOException) {
            return null
        }
        val cover = File(cache, "$key.jpg").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        return SongInfo(lines.getOrNull(1)?.ifEmpty { null }, cover?.asImageBitmap(), lines[0].toIntOrNull() ?: 0)
    }

    /** Null if a cloud song can't be reached right now, so it's tried again later. */
    private fun extract(song: Song, key: String): SongInfo? {
        val retriever = MediaMetadataRetriever()
        val cloudSong = if (Clouds.cloudOf(song.uri) != null) CloudSongReader(clouds, song.uri) else null
        try {
            if (cloudSong != null) retriever.setDataSource(cloudSong) else retriever.setDataSource(context, song.uri)
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()?.ifEmpty { null }
            val data = retriever.embeddedPicture
            val cover = data?.let { decodeSmall(it, COVER_SIDE) }
            val id = data?.contentHashCode() ?: 0
            if (cloudSong?.failed == true) return null
            store(key, artist, cover, id)
            return SongInfo(artist, cover?.asImageBitmap(), id)
        } catch (_: RuntimeException) {
            // Not a song Android can read. Not stored, in case it's only unavailable right now.
            return if (cloudSong?.failed == true) null else SongInfo(null, null, 0)
        } finally {
            retriever.release()
            cloudSong?.close()
        }
    }

    private fun store(key: String, artist: String?, cover: Bitmap?, coverId: Int) {
        try {
            cache.mkdirs()
            if (cover != null) File(cache, "$key.jpg").outputStream().use { cover.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            File(cache, "$key.txt").writeText("$coverId\n${artist.orEmpty()}")
        } catch (_: IOException) {
            // Only makes the next look slower.
        }
    }

    private fun keyOf(song: Song): String =
        MessageDigest.getInstance("SHA-256").digest("${song.uri}|${song.fileName}".toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    private companion object {
        const val COVER_SIDE = 400
    }
}

/** Shrinks while decoding, so a huge picture can't use up the phone's memory. The shorter side ends up at least [side]. */
internal fun decodeSmall(data: ByteArray, side: Int): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, options)
    var sample = 1
    while (minOf(options.outWidth, options.outHeight) / (sample * 2) >= side) sample *= 2
    options.inJustDecodeBounds = false
    options.inSampleSize = sample
    return BitmapFactory.decodeByteArray(data, 0, data.size, options)
}
