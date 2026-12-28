package app.mymusic.cloud

import android.content.Context
import android.net.Uri
import app.mymusic.converter.AudioFormat
import app.mymusic.converter.ConversionException
import app.mymusic.converter.Playlist
import app.mymusic.converter.PlaylistDownloader
import app.mymusic.converter.Problem
import app.mymusic.converter.YouTubeSource
import app.mymusic.library.Folder
import app.mymusic.library.FolderContents
import app.mymusic.library.SavedSongs
import app.mymusic.library.Song
import app.mymusic.songs.LinkedSongs
import app.mymusic.songs.SongIndex
import app.mymusic.trimmer.TrimViewModel.Companion.mimeTypeOf
import com.yausername.youtubedl_android.YoutubeDL
import java.io.File
import java.io.IOException
import java.util.UUID

/** Downloads cloud songs to Music/Harmony as they are, and hands everything else to [youTube]. */
class CloudSource(context: Context, private val clouds: Clouds, private val youTube: YouTubeSource, private val links: LinkedSongs, private val index: SongIndex) : PlaylistDownloader.Source by youTube {
    private val library = SavedSongs(context)
    private val temporary = File(context.cacheDir, "cloud-downloads")

    /** Which cloud song became which saved song, so downloading an album again only fetches what's new. */
    private val saved = context.getSharedPreferences("saved_cloud", Context.MODE_PRIVATE)

    override fun owned(songs: List<Playlist.Entry>, isCancelled: () -> Boolean) =
        youTube.owned(songs.map(::withFacts), isCancelled) { if (isCloud(it.id)) savedFrom(it.id) else youTube.savedFrom(it.id) }

    /** The song list may know a cloud song's artist and length without opening it. */
    private fun withFacts(song: Playlist.Entry): Playlist.Entry {
        val facts = (if (isCloud(song.id)) index.cloudFacts(song.id) else null) ?: return song
        return song.copy(artist = facts.artist, seconds = facts.seconds, bytes = facts.bytes)
    }

    private fun savedFrom(id: String): Song? =
        saved.getString(id, null)?.let(Uri::parse)?.let { uri -> library.nameOf(uri)?.let { Song(uri, it) } }

    override fun convertAndSave(song: Playlist.Entry, folder: String, format: AudioFormat, processId: String, isCancelled: () -> Boolean) {
        if (!isCloud(song.id)) return youTube.convertAndSave(song, folder, format, processId, isCancelled)
        if (!SavedSongs.SUPPORTED) throw ConversionException(Problem.NEEDS_ANDROID_10, null)
        val dir = File(temporary, UUID.randomUUID().toString())
        try {
            val file = File(dir, fileNameFor(song.title))
            explained { download(Uri.parse(song.id), file, isCancelled) }
            val result = try {
                library.saveIn(song.path.orEmpty(), file, mimeTypeOf(file.extension))
            } catch (e: IOException) {
                throw ConversionException(Problem.SAVE, e.message)
            }
            saved.edit().putString(song.id, result.uri.toString()).apply()
            links.remove(song.path.orEmpty(), song.id)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun download(song: Uri, file: File, isCancelled: () -> Boolean) = clouds.read(song) { input, size ->
        file.parentFile?.mkdirs()
        val output = try {
            file.outputStream()
        } catch (e: IOException) {
            throw ConversionException(Problem.SAVE, e.message)
        }
        output.use {
            val buffer = ByteArray(64 * 1024)
            while (true) {
                if (isCancelled()) throw YoutubeDL.CanceledException()
                val count = try {
                    input.read(buffer)
                } catch (e: IOException) {
                    throw CloudException(CloudProblem.NETWORK, e.message)
                }
                if (count < 0) break
                try {
                    output.write(buffer, 0, count)
                } catch (e: IOException) {
                    throw ConversionException(Problem.SAVE, e.message)
                }
            }
        }
        if (size >= 0 && file.length() != size) throw CloudException(CloudProblem.NETWORK)
    }

    /** Everything in [folder] and below, to save in [path] with the same folders inside. */
    fun list(folder: Folder, path: String): Playlist {
        if (!SavedSongs.SUPPORTED) throw ConversionException(Problem.NEEDS_ANDROID_10, null)
        return explained { Playlist(folder.name, layout(folder, path, clouds::contents)) }
    }

    companion object {
        private fun isCloud(songId: String) = Clouds.cloudOf(Uri.parse(songId)) != null

        private fun <T> explained(run: () -> T): T = try {
            run()
        } catch (e: CloudException) {
            throw ConversionException(
                when (e.problem) {
                    CloudProblem.NETWORK -> Problem.NETWORK
                    CloudProblem.SIGN_IN, CloudProblem.SETUP, CloudProblem.GOOGLE_API_OFF -> Problem.CLOUD_SIGN_IN
                    CloudProblem.GONE -> Problem.UNAVAILABLE
                    CloudProblem.OTHER -> Problem.UNKNOWN
                },
                e.message,
            )
        }

        fun entry(song: Song, path: String) = Playlist.Entry(song.uri.toString(), song.fileName, path = path)

        /** Folder names as they'll be on the phone, joined. */
        fun pathOf(names: List<String>) = names.map { SavedSongs.cleanFolder(it).ifEmpty { "Folder" } }.joinToString("/")

        /** Google Drive allows names that a phone doesn't. */
        internal fun fileNameFor(name: String): String {
            val extension = name.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }
            val title = SavedSongs.cleanFolder(if (extension.isEmpty()) name else name.substringBeforeLast('.')).ifEmpty { "Song" }
            return "$title.${extension.ifEmpty { "mp3" }}"
        }

        internal fun layout(folder: Folder, path: String, contents: (Folder) -> FolderContents): List<Playlist.Entry> {
            // Google Drive's shortcuts can lead back to a folder further up.
            val seen = mutableSetOf<String>()
            fun inside(folder: Folder, path: String): List<Playlist.Entry> {
                if (!seen.add(folder.id)) return emptyList()
                val here = contents(folder)
                return here.songs.map { entry(it, path) } + here.folders.flatMap { inside(it, "$path/${pathOf(listOf(it.name))}") }
            }
            return inside(folder, path).distinctBy { it.id }
        }
    }
}
