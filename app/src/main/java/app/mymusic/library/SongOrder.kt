package app.mymusic.library

import android.content.Context
import androidx.core.content.edit
import com.fasterxml.jackson.databind.ObjectMapper

/** The order you chose for the songs in a folder. Only Harmony uses it; the files stay as they are. */
class SongOrder(context: Context) {
    private val prefs = context.getSharedPreferences("song_order", Context.MODE_PRIVATE)
    private val json = ObjectMapper()

    fun save(folderId: String, songs: List<Song>) = prefs.edit {
        putString(folderId, json.writeValueAsString(songs.map { it.uri.toString() }))
    }

    fun clear(folderId: String) = prefs.edit { remove(folderId) }

    val folderIds: Set<String> get() = prefs.all.keys

    fun apply(folderId: String, songs: List<Song>): List<Song> {
        val order = prefs.getString(folderId, null) ?: return songs
        return arranged(songs, json.readTree(order).map { it.asText() }) { it.uri.toString() }
    }

    companion object {
        /** Songs added since the order was chosen go at the end. */
        internal fun <T> arranged(items: List<T>, order: List<String>, key: (T) -> String): List<T> {
            val places = order.withIndex().associate { it.value to it.index }
            return items.sortedBy { places[key(it)] ?: Int.MAX_VALUE }
        }
    }
}
