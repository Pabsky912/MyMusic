package app.mymusic.converter

import android.content.Context
import android.net.Uri
import app.mymusic.library.SavedSongs
import app.mymusic.library.Song
import app.mymusic.songs.LinkedSongs
import app.mymusic.songs.SongIndex
import java.io.IOException

/** Connects [PlaylistDownloader] to the real converter and library. */
class YouTubeSource(context: Context, private val converter: Converter, private val songs: SongIndex, private val links: LinkedSongs) : PlaylistDownloader.Source {
    private val library = SavedSongs(context)

    /** Which video became which saved song, so running a playlist again only fetches what's new. Stays on the phone. */
    private val saved = context.getSharedPreferences("saved_videos", Context.MODE_PRIVATE)

    override fun list(link: String, processId: String): Playlist {
        if (!SavedSongs.SUPPORTED) throw ConversionException(Problem.NEEDS_ANDROID_10, null)
        return converter.playlist(link, processId)
    }

    /** The song saved from this video, if it's still on the phone. */
    fun savedFrom(videoId: String): Song? =
        saved.getString(videoId, null)?.let(Uri::parse)?.let { uri -> library.nameOf(uri)?.let { Song(uri, it) } }

    fun remember(videoId: String, song: Song) = saved.edit().putString(videoId, song.uri.toString()).apply()

    override fun owned(songs: List<Playlist.Entry>, isCancelled: () -> Boolean) = owned(songs, isCancelled) { savedFrom(it.id) }

    /** [exact] finds the very same download; the rest are compared with every song on the phone. */
    fun owned(songs: List<Playlist.Entry>, isCancelled: () -> Boolean, exact: (Playlist.Entry) -> Song?): Map<String, PlaylistDownloader.Owned> {
        val same = songs.mapNotNull { song -> exact(song)?.let { song.id to ownedAs(song, it, exact = true) } }.toMap()
        val rest = songs.filter { it.id !in same }
        if (rest.isEmpty()) return same
        val onPhone = this.songs.readPhone(isCancelled)
        return same + rest.mapNotNull { song -> this.songs.onPhone(song.facts, onPhone)?.let { song.id to ownedAs(song, it.song, exact = false) } }
    }

    private fun ownedAs(song: Playlist.Entry, copy: Song, exact: Boolean) = PlaylistDownloader.Owned(exact) { folder ->
        val path = song.path ?: SavedSongs.cleanFolder(folder)
        // Songs already in the right folder need no link.
        if (library.folderOf(copy.uri) != path) links.add(path, song.id, copy)
    }

    override fun convertAndSave(
        song: Playlist.Entry,
        folder: String,
        format: AudioFormat,
        processId: String,
        isCancelled: () -> Boolean,
    ) {
        if (!SavedSongs.SUPPORTED) throw ConversionException(Problem.NEEDS_ANDROID_10, null)
        converter.fetch(song.link, format, processId, isCancelled, onProgress = { _, _ -> }, track = song.track) { file ->
            val result = try {
                library.save(file, format.mimeType, folder)
            } catch (e: IOException) {
                throw ConversionException(Problem.SAVE, e.message)
            }
            remember(song.id, result)
            links.remove(SavedSongs.cleanFolder(folder), song.id)
        }
    }

    override fun cancel(processId: String) = converter.cancel(processId)

    override fun finished() = converter.updateIfDue()
}
