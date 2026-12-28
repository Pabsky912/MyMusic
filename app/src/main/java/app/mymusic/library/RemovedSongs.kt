package app.mymusic.library

import android.content.Context
import androidx.core.content.edit

/** Songs you took out of a folder. Only Harmony stops showing them there; the files stay where they are. */
class RemovedSongs(context: Context) {
    private val prefs = context.getSharedPreferences("removed_songs", Context.MODE_PRIVATE)

    val folderIds: Set<String> get() = prefs.all.keys

    /** Addresses of the songs taken out of a folder. */
    fun from(folderId: String): Set<String> = prefs.getStringSet(folderId, null).orEmpty()

    fun add(folderId: String, song: Song) = prefs.edit { putStringSet(folderId, from(folderId) + song.uri.toString()) }

    fun clear(folderId: String) = prefs.edit { remove(folderId) }
}
