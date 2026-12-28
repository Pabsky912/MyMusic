package app.mymusic.library

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import java.io.FileNotFoundException

/**
 * Offers a song as a file with its own name and its true type, so the phone that gets it knows which app opens it.
 * Other apps can only open the exact songs you send them.
 */
class SongFileProvider : ContentProvider() {
    override fun onCreate() = true

    override fun getType(uri: Uri) = typeOf(uri.lastPathSegment.orEmpty())

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor {
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val row = columns.map {
            when (it) {
                OpenableColumns.DISPLAY_NAME -> uri.lastPathSegment
                OpenableColumns.SIZE -> open(uri).use { file -> file.statSize.takeIf { size -> size >= 0 } }
                else -> null
            }
        }
        return MatrixCursor(columns, 1).apply { addRow(row) }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Songs can only be read")
        return open(uri)
    }

    private fun open(uri: Uri): ParcelFileDescriptor {
        val source = sourceOf(uri) ?: throw FileNotFoundException()
        // Read with Harmony's own access, not the receiving app's.
        val caller = Binder.clearCallingIdentity()
        try {
            return requireNotNull(context).contentResolver.openFileDescriptor(source, "r") ?: throw FileNotFoundException()
        } finally {
            Binder.restoreCallingIdentity(caller)
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = throw UnsupportedOperationException()

    companion object {
        private const val AUTHORITY = "app.mymusic.songfiles"
        private const val CODING = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

        private fun extensionOf(fileName: String) = fileName.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }

        fun typeOf(fileName: String): String = when (val extension = extensionOf(fileName)) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "opus", "ogg" -> "audio/ogg"
            "flac" -> "audio/flac"
            "wav" -> "audio/x-wav"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "audio/*"
        }

        /** Says "a file" instead of "audio". Harmony opens these itself (see the manifest), because hardly any other app does. */
        fun fileTypeOf(fileName: String): String = extensionOf(fileName).let { if (it.isEmpty()) "*/*" else "application/x-$it" }

        fun uriFor(song: Song): Uri = Uri.Builder().scheme("content").authority(AUTHORITY)
            .appendPath(Base64.encodeToString(song.uri.toString().toByteArray(), CODING))
            .appendPath(song.fileName)
            .build()

        private fun sourceOf(uri: Uri): Uri? {
            val coded = uri.pathSegments.takeIf { it.size == 2 }?.first() ?: return null
            val source = runCatching { Uri.parse(String(Base64.decode(coded, CODING))) }.getOrNull()
            return source?.takeIf { it.scheme == "content" && it.authority != AUTHORITY }
        }
    }
}
