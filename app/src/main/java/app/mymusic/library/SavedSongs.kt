package app.mymusic.library

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import java.io.File
import java.io.IOException

/**
 * Songs saved with one tap, kept in Music/MyMusic. They stay on the phone if the app is removed.
 * Android 10 and newer let an app do this without permission to see any other files.
 */
class SavedSongs(context: Context) {
    private val resolver = context.contentResolver

    @RequiresApi(Build.VERSION_CODES.Q)
    @Throws(IOException::class)
    fun save(file: File, mimeType: String, folder: String = ""): Song {
        val details = ContentValues().apply {
            put(Media.DISPLAY_NAME, file.name)
            put(Media.MIME_TYPE, mimeType)
            put(Media.RELATIVE_PATH, pathOf(cleanFolder(folder)))
            put(Media.IS_PENDING, 1)
        }
        val uri = try {
            resolver.insert(collection, details)
        } catch (e: RuntimeException) {
            throw IOException(e)
        } ?: throw IOException("Couldn't create the song")
        try {
            val output = resolver.openOutputStream(uri, "w") ?: throw IOException("No output")
            output.use { out -> file.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw IOException(e)
        }
        return Song(uri, file.name)
    }

    /** Songs directly in [folder], which is one of [folders] or empty for the top. */
    fun list(folder: String = ""): List<Song> =
        query("${Media.RELATIVE_PATH} = ?", pathOf(folder)) { uri, name, _ -> Song(uri, name) }
            .sortedWith(compareBy(NaturalOrder) { it.fileName })

    /** One folder for each playlist. */
    fun folders(): List<String> =
        query("${Media.RELATIVE_PATH} LIKE ?", "$PATH%") { _, _, path -> path.removePrefix(PATH).substringBefore('/') }
            .filter { it.isNotEmpty() }.distinct().sortedWith(NaturalOrder)

    fun isEmpty(): Boolean = query("${Media.RELATIVE_PATH} LIKE ?", "$PATH%") { uri, _, _ -> uri }.isEmpty()

    fun exists(song: Uri): Boolean = try {
        resolver.query(song, arrayOf(Media._ID), null, null, null)?.use { it.count > 0 } ?: false
    } catch (_: RuntimeException) {
        false
    }

    private fun <T> query(filter: String, argument: String, read: (uri: Uri, name: String, path: String) -> T): List<T> {
        if (!SUPPORTED) return emptyList()
        val columns = arrayOf(Media._ID, Media.DISPLAY_NAME, Media.RELATIVE_PATH)
        val cursor = resolver.query(collection, columns, filter, arrayOf(argument), null) ?: return emptyList()
        return cursor.use {
            buildList {
                while (it.moveToNext()) add(read(ContentUris.withAppendedId(collection, it.getLong(0)), it.getString(1).orEmpty(), it.getString(2).orEmpty()))
            }
        }
    }

    private val collection
        @RequiresApi(Build.VERSION_CODES.Q)
        get() = Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    companion object {
        const val FOLDER = "MyMusic"
        private const val PATH = "Music/$FOLDER/"

        private fun pathOf(folder: String) = if (folder.isEmpty()) PATH else "$PATH$folder/"

        /** Turns a playlist title into a folder name every Android version accepts. */
        internal fun cleanFolder(title: String): String =
            title.map { if (it in "/\\:*?\"<>|%" || it.isISOControl()) ' ' else it }.joinToString("")
                .replace(Regex(" +"), " ").trim(' ', '.').take(80).trim(' ', '.')

        @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.Q)
        val SUPPORTED = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    }
}
