package app.mymusic.library

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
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
    fun save(file: File, mimeType: String): Song {
        val details = ContentValues().apply {
            put(Media.DISPLAY_NAME, file.name)
            put(Media.MIME_TYPE, mimeType)
            put(Media.RELATIVE_PATH, PATH)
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

    fun list(): List<Song> {
        if (!SUPPORTED) return emptyList()
        val columns = arrayOf(Media._ID, Media.DISPLAY_NAME)
        val cursor = resolver.query(collection, columns, "${Media.RELATIVE_PATH} = ?", arrayOf(PATH), null) ?: return emptyList()
        return cursor.use {
            buildList { while (it.moveToNext()) add(Song(ContentUris.withAppendedId(collection, it.getLong(0)), it.getString(1).orEmpty())) }
        }.sortedWith(compareBy(NaturalOrder) { it.fileName })
    }

    private val collection
        @RequiresApi(Build.VERSION_CODES.Q)
        get() = Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    companion object {
        const val FOLDER = "MyMusic"
        private const val PATH = "Music/$FOLDER/"

        @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.Q)
        val SUPPORTED = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    }
}
