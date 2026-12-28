package app.mymusic.library

import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import androidx.annotation.RequiresApi
import app.mymusic.cloud.Clouds
import java.io.File
import java.io.IOException

/**
 * What deleting would do. [songs] are the files that go. [alsoIn] are other folders and libraries that show some of them,
 * and [mentions] are the songs as those know them.
 */
data class DeletePlan(val songs: List<Song>, val alsoIn: List<Folder> = emptyList(), val mentions: List<Song> = emptyList(), /** How many of [songs] you had taken out of the folder. */ val hidden: Int = 0)

/** Deletes songs from the phone, only after you've said yes. Cloud drives are never touched. */
class SongDeletion(private val context: Context, private val library: MusicLibrary) {
    private val resolver = context.contentResolver

    fun canDelete(folder: Folder): Boolean = when {
        folder == MusicLibrary.HOME || OwnLibraries.isOwn(folder.id) || Clouds.isCloud(folder.id) || folder.id.startsWith(MusicLibrary.ARTISTS) -> false
        folder == MusicLibrary.SAVED || folder.id.startsWith(MusicLibrary.SAVED_PREFIX) -> SavedSongs.SUPPORTED
        else -> library.chosenIsPhoneStorage && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    }

    fun canDelete(song: Song): Boolean = when (song.uri.authority) {
        MediaStore.AUTHORITY -> SavedSongs.SUPPORTED
        MusicLibrary.PHONE_STORAGE -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        else -> false
    }

    /** Only files really inside [folder]. Songs it shows from elsewhere stay on the phone. */
    @Throws(IOException::class)
    fun plan(folder: Folder): DeletePlan = plan(library.filesUnder(folder), inside = folder)

    fun plan(song: Song): DeletePlan = plan(listOf(song), inside = null)

    private fun plan(songs: List<Song>, inside: Folder?): DeletePlan {
        val places = songs.mapNotNull { placeOf(it.uri) }.toSet()
        val addresses = songs.map { it.uri }.toSet()
        val mentions = library.mentions().filter { (folder, _) -> inside == null || !isInside(folder.id, inside) }
            .mapValues { (_, listed) -> listed.filter { it.uri in addresses || placeOf(it.uri) in places } }.filterValues { it.isNotEmpty() }
        val removed = if (inside == null) emptySet() else library.removed.folderIds.filter { isInside(it, inside) }.flatMap(library.removed::from).toSet()
        return DeletePlan(songs, mentions.keys.toList(), mentions.values.flatten().distinctBy { it.uri }, songs.count { it.uri.toString() in removed })
    }

    /**
     * Android must ask you about songs that Harmony didn't save itself. Returns that question,
     * or null if there's nothing to ask. Nothing has been deleted yet.
     */
    fun permission(plan: DeletePlan): IntentSender? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val others = plan.songs.mapNotNull(::mediaUri).filterNot(::isOurs).take(MOST_AT_ONCE)
        if (others.isEmpty()) return null
        return try {
            MediaStore.createDeleteRequest(resolver, others).intentSender
        } catch (_: RuntimeException) {
            null
        }
    }

    /** Deletes what's left after [permission] and tidies up. Returns the songs that are still there. */
    fun delete(plan: DeletePlan, folder: Folder?): List<Song> {
        val left = plan.songs.filter { song ->
            if (!exists(song.uri)) return@filter false
            try {
                mediaUri(song)?.let { resolver.delete(it, null, null) }
            } catch (_: RuntimeException) {
                // Not ours, and Android didn't let us.
            }
            exists(song.uri)
        }
        library.own.forget(plan.mentions.map { it.uri }.filterNot(::exists).toSet())
        if (folder != null && left.isEmpty()) {
            MusicLibrary.savedPathOf(folder)?.let(library.links::clear)
            MusicLibrary.placeOf(folder)?.let(::deleteEmptyFolders)
        }
        return left
    }

    /** The folder on the phone stays if it holds anything besides songs. Older versions of Android don't let Harmony check. */
    fun folderStays(folder: Folder): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
        MusicLibrary.placeOf(folder)?.let { @Suppress("DEPRECATION") File(Environment.getExternalStorageDirectory(), it).isDirectory } == true

    /** Where a song is, such as "Music/Harmony/Fiesta/Song.mp3", however it's addressed. */
    fun placeOf(song: Uri): String? = when (song.authority) {
        MusicLibrary.PHONE_STORAGE -> runCatching { DocumentsContract.getDocumentId(song) }.getOrNull()?.removePrefix("primary:")
        MediaStore.AUTHORITY -> if (SavedSongs.SUPPORTED) savedPlace(song) else null
        else -> null
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun savedPlace(song: Uri): String? {
        val folder = read(song, Media.RELATIVE_PATH) ?: return null
        return folder + (read(song, Media.DISPLAY_NAME) ?: return null)
    }

    private fun deleteEmptyFolders(place: String) {
        @Suppress("DEPRECATION")
        val top = File(Environment.getExternalStorageDirectory(), place)
        // Only ever folders: deleting one that isn't empty fails.
        top.walkBottomUp().filter { it.isDirectory }.forEach { it.delete() }
    }

    /** The song's address in Android's own music list, which is what can be deleted. */
    private fun mediaUri(song: Song): Uri? {
        if (!SavedSongs.SUPPORTED) return null
        if (song.uri.authority == MediaStore.AUTHORITY) return song.uri
        return try {
            val found = MediaStore.getMediaUri(context, song.uri) ?: return null
            ContentUris.withAppendedId(Media.getContentUri(found.pathSegments[0]), ContentUris.parseId(found))
        } catch (_: RuntimeException) {
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun isOurs(song: Uri) = read(song, Media.OWNER_PACKAGE_NAME) == context.packageName

    private fun exists(song: Uri): Boolean = try {
        resolver.query(song, null, null, null, null)?.use { it.count > 0 } ?: false
    } catch (_: RuntimeException) {
        false
    }

    private fun read(song: Uri, column: String): String? = try {
        resolver.query(song, arrayOf(column), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (_: RuntimeException) {
        null
    }

    companion object {
        /** Android refuses bigger questions. */
        private const val MOST_AT_ONCE = 2000

        internal fun isInside(id: String, folder: Folder) =
            id == folder.id || id.startsWith("${folder.id}/") || (folder == MusicLibrary.SAVED && id.startsWith(MusicLibrary.SAVED_PREFIX))
    }
}
