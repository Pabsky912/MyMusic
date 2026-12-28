package app.mymusic.songs

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import app.mymusic.library.Song
import com.fasterxml.jackson.databind.ObjectMapper

/**
 * Songs a playlist's folder shows although their file is somewhere else on the phone, because they weren't downloaded twice.
 * Folders are paths in Music/Harmony, such as "Album/CD 1".
 */
class LinkedSongs(private val context: Context) {
    private val prefs = context.getSharedPreferences("linked_songs", Context.MODE_PRIVATE)
    private val json = ObjectMapper()

    /** [id] is what would have been downloaded. */
    @Synchronized
    fun add(path: String, id: String, song: Song) = change(path) { it + (id to song) }

    @Synchronized
    fun remove(path: String, id: String) = change(path) { it - id }

    /** Forgets the songs linked in [path] and the folders inside it. Their files stay. */
    @Synchronized
    fun clear(path: String) = prefs.edit { prefs.all.keys.filter { path.isEmpty() || it == path || it.startsWith("$path/") }.forEach(::remove) }

    fun all(): Map<String, List<Song>> = prefs.all.keys.associateWith(::songs)

    /** Leaves out songs that have been deleted since. */
    fun songs(path: String): List<Song> = read(path).values.filter(::exists)

    /** Folders directly in [parent] that show linked songs. */
    fun folders(parent: String): List<String> {
        val start = if (parent.isEmpty()) "" else "$parent/"
        return prefs.all.keys.filter { it.startsWith(start) && it != parent && songs(it).isNotEmpty() }
            .map { it.removePrefix(start).substringBefore('/') }.filter { it.isNotEmpty() }.distinct()
    }

    private fun exists(song: Song) = try {
        context.contentResolver.query(song.uri, null, null, null, null)?.use { it.count > 0 } ?: false
    } catch (_: RuntimeException) {
        false
    }

    private fun read(path: String): Map<String, Song> = prefs.getString(path, null)?.let(json::readTree)?.associate {
        it.path("id").asText() to Song(Uri.parse(it.path("uri").asText()), it.path("name").asText())
    }.orEmpty()

    private fun change(path: String, change: (Map<String, Song>) -> Map<String, Song>) {
        val before = read(path)
        val songs = change(before)
        if (songs == before) return
        val list = json.createArrayNode()
        songs.forEach { (id, song) -> list.addObject().put("id", id).put("uri", song.uri.toString()).put("name", song.fileName) }
        prefs.edit { if (songs.isEmpty()) remove(path) else putString(path, json.writeValueAsString(list)) }
    }
}
