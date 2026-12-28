package app.mymusic.library

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import java.io.File
import java.io.IOException

/**
 * Songs saved with one tap, kept in Music/Harmony. They stay on the phone if the app is removed.
 * Android 10 and newer let an app do this without permission to see any other files.
 */
class SavedSongs(context: Context) {
    private val resolver = context.contentResolver

    /** Saves to a folder named after [folder], such as a playlist's title. */
    @RequiresApi(Build.VERSION_CODES.Q)
    @Throws(IOException::class)
    fun save(file: File, mimeType: String, folder: String = ""): Song = saveIn(cleanFolder(folder), file, mimeType)

    /** Saves to exactly [path], such as "Album/CD 1". Every part must have been through [cleanFolder]. */
    @RequiresApi(Build.VERSION_CODES.Q)
    @Throws(IOException::class)
    fun saveIn(path: String, file: File, mimeType: String): Song {
        val details = ContentValues().apply {
            put(Media.DISPLAY_NAME, file.name)
            put(Media.MIME_TYPE, mimeType)
            put(Media.RELATIVE_PATH, pathOf(path))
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

    /** The names of the folders directly in [parent]: one for each playlist, or the folders inside an album. */
    fun folders(parent: String = ""): List<String> =
        query("${Media.RELATIVE_PATH} LIKE ?", "${pathOf(parent)}%") { _, _, path -> path }
            // "_" in a name matches any letter in the query.
            .filter { it.startsWith(pathOf(parent)) }.map { it.removePrefix(pathOf(parent)).substringBefore('/') }
            .filter { it.isNotEmpty() }.distinct().sortedWith(NaturalOrder)

    fun isEmpty(): Boolean = query("${Media.RELATIVE_PATH} LIKE ?", "$PATH%") { uri, _, _ -> uri }.isEmpty()

    fun exists(song: Uri): Boolean = nameOf(song) != null

    /** Null if the song has been deleted. */
    fun nameOf(song: Uri): String? = detail(song, Media.DISPLAY_NAME)

    /** Which folder in Music/Harmony a saved song is in. Null for songs elsewhere. */
    fun folderOf(song: Uri): String? =
        // The same file has another address if you picked a folder that contains Harmony's.
        if (song.authority == MusicLibrary.PHONE_STORAGE) {
            runCatching { DocumentsContract.getDocumentId(song) }.getOrNull()?.let(MusicLibrary::savedPathOf)?.substringBeforeLast('/', "")
        } else if (SUPPORTED) detail(song, Media.RELATIVE_PATH)?.takeIf { it.startsWith(PATH) }?.removePrefix(PATH)?.trimEnd('/') else null

    private fun detail(song: Uri, column: String): String? = try {
        resolver.query(song, arrayOf(column), null, null, null)?.use { if (it.moveToFirst()) it.getString(it.getColumnIndexOrThrow(column)) else null }
    } catch (_: RuntimeException) {
        null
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
        const val FOLDER = "Harmony"
        const val PLACE = "Music/$FOLDER"
        private const val PATH = "$PLACE/"

        private fun pathOf(folder: String) = if (folder.isEmpty()) PATH else "$PATH$folder/"

        /** Turns a playlist title into a folder name every Android version accepts. */
        internal fun cleanFolder(title: String): String =
            title.map { if (it in "/\\:*?\"<>|%" || it.isISOControl()) ' ' else it }.joinToString("")
                .replace(Regex(" +"), " ").trim(' ', '.').take(80).trim(' ', '.')

        @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.Q)
        val SUPPORTED = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    }
}
