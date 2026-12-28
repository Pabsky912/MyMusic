package app.mymusic.converter

import android.content.Context
import android.net.Uri
import app.mymusic.library.SavedSongs
import java.io.IOException

/** Connects [PlaylistDownloader] to the real converter and library. */
class YouTubeSource(context: Context, private val converter: Converter) : PlaylistDownloader.Source {
    private val library = SavedSongs(context)

    /** Which video became which saved song, so running a playlist again only fetches what's new. Stays on the phone. */
    private val saved = context.getSharedPreferences("saved_videos", Context.MODE_PRIVATE)

    override fun list(link: String, processId: String): Playlist {
        if (!SavedSongs.SUPPORTED) throw ConversionException(Problem.NEEDS_ANDROID_10, null)
        return converter.playlist(link, processId)
    }

    override fun isSaved(songId: String): Boolean = saved.getString(songId, null)?.let { library.exists(Uri.parse(it)) } ?: false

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
            saved.edit().putString(song.id, result.uri.toString()).apply()
        }
    }

    override fun cancel(processId: String) = converter.cancel(processId)

    override fun finished() = converter.updateIfDue()
}
