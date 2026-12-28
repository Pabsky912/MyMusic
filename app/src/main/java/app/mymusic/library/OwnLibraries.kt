package app.mymusic.library

import android.content.Context
import android.net.Uri
import com.fasterxml.jackson.databind.ObjectMapper
import java.util.UUID

/** Libraries you put together yourself. They point at songs, so nothing is copied and deleting one keeps its songs. */
class OwnLibraries(context: Context) {
    private val prefs = context.getSharedPreferences("own_libraries", Context.MODE_PRIVATE)
    private val json = ObjectMapper()

    fun folders(): List<Folder> = prefs.all.keys.filter { it.startsWith(PREFIX) }
        .map { Folder(it, read(it).path("name").asText("")) }
        .sortedWith(compareBy(NaturalOrder) { it.name })

    fun songs(id: String): List<Song> =
        read(id).path("songs").map { Song(Uri.parse(it.path("uri").asText()), it.path("name").asText()) }

    fun create(folder: Folder) = write(folder.id, folder.name, emptyList())

    fun add(id: String, songs: List<Song>) = write(id, read(id).path("name").asText(""), (songs(id) + songs).distinctBy { it.uri })

    fun remove(id: String, song: Song) = write(id, read(id).path("name").asText(""), songs(id).filter { it.uri != song.uri })

    fun delete(id: String) = prefs.edit().remove(id).apply()

    private fun read(id: String) = json.readTree(prefs.getString(id, null) ?: "{}")

    private fun write(id: String, name: String, songs: List<Song>) {
        val root = json.createObjectNode().put("name", name)
        val list = root.putArray("songs")
        songs.forEach { list.addObject().put("uri", it.uri.toString()).put("name", it.fileName) }
        prefs.edit().putString(id, json.writeValueAsString(root)).apply()
    }

    companion object {
        private const val PREFIX = "mymusic:own/"

        fun isOwn(id: String) = id.startsWith(PREFIX)

        fun newId() = PREFIX + UUID.randomUUID()
    }
}
