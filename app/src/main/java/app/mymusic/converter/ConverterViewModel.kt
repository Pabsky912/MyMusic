package app.mymusic.converter

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mymusic.HarmonyApp
import app.mymusic.finder.SpotifyLink
import app.mymusic.library.Song
import app.mymusic.songs.Copy
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

data class ConverterState(
    val link: String = "",
    val format: AudioFormat = AudioFormat.MP3,
    val step: Step? = null,
    val progress: Float? = null,
    val song: File? = null,
    val savedName: String? = null,
    /** Set when the song went into the library, so it can be played from here. */
    val savedSong: Song? = null,
    val problem: Problem? = null,
    val problemDetail: String? = null,
    /** The song this link already gave you, so converting waits for you to insist. */
    val owned: Song? = null,
    /** A song on the phone that looks the same as the finished one. */
    val alike: Copy? = null,
    /** Where [song] came from. Unknown if Android closed the app in between. */
    val videoId: String? = null,
) {
    val busy get() = step != null
}

class ConverterViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as HarmonyApp
    private val converter = app.converter
    private val _state = MutableStateFlow(ConverterState(song = converter.pendingSong()))
    val state = _state.asStateFlow()

    private val playlists = app.playlists
    val playlist = playlists.state

    val finder = app.finder
    private val _spotifyText = MutableStateFlow("")
    val spotifyText = _spotifyText.asStateFlow()

    @Volatile private var currentJob: String? = null

    private val prefs = application.getSharedPreferences("converter", Context.MODE_PRIVATE)
    private val _automatic = MutableStateFlow(prefs.getBoolean("automatic", false))

    /** Songs found for a Spotify list download without waiting for you, if Harmony is sure about them. */
    val automatic = _automatic.asStateFlow()

    fun setAutomatic(on: Boolean) {
        prefs.edit { putBoolean("automatic", on) }
        _automatic.value = on
    }

    private fun find(text: String, name: String = "") = finder.start(text, name, if (_automatic.value) ::downloadSure else null)

    private fun downloadSure(songs: Playlist): Boolean {
        if (playlists.state.value.running) return false
        playlists.start(songs, _state.value.format)
        return true
    }

    init {
        // Get the slow first-time unpacking out of the way while you paste a link.
        // If it fails, convert() tries again and reports the problem.
        viewModelScope.launch(Dispatchers.IO) { runCatching { converter.prepare() } }
    }

    fun onFormatChanged(format: AudioFormat) = _state.update { it.copy(format = format) }

    fun onLinkChanged(link: String) = _state.update { it.copy(link = link, problem = null, problemDetail = null, savedName = null, savedSong = null, owned = null) }

    /** A link shared from another app is filled in, never started: you decide when to convert. */
    fun onLinkShared(text: String) {
        val spotify = SpotifyLink.findAll(text)
        if (spotify.isNotEmpty()) onSpotifyChanged(spotify.joinToString("\n") { "https://open.spotify.com/${it.type.name.lowercase()}/${it.id}" })
        else if (!_state.value.busy) onLinkChanged(YouTubeLink.clean(text) ?: text.take(500))
    }

    /** Stops at songs you already have, unless [anyway]. */
    fun convert(anyway: Boolean = false) {
        if (_state.value.busy) return
        val format = _state.value.format
        val link = YouTubeLink.parse(_state.value.link)
        if (link == null) {
            _state.update { it.copy(problem = Problem.BAD_LINK, problemDetail = null) }
            return
        }
        val video = link.substringAfter("v=")
        val job = UUID.randomUUID().toString()
        currentJob = job
        _state.update { ConverterState(link = it.link, format = format, step = Step.PREPARING) }
        val stop = { cancel() }
        app.converting.value = stop
        viewModelScope.launch(Dispatchers.IO) {
            val owned = if (anyway) null else app.youTube.savedFrom(video)
            if (owned != null) {
                _state.update { if (currentJob == job) ConverterState(link = it.link, format = format, owned = owned) else ConverterState(link = it.link, format = format) }
                return@launch
            }
            val result = runCatching {
                converter.convert(link, format, job, isCancelled = { currentJob != job }) { step, progress ->
                    _state.update { if (currentJob == job) it.copy(step = step, progress = progress) else it }
                }
            }
            val cancelled = currentJob != job
            if (cancelled && result.isSuccess) converter.discard()
            _state.update { old ->
                val error = result.exceptionOrNull()
                when {
                    cancelled || error is YoutubeDL.CanceledException -> ConverterState(link = old.link, format = format)
                    error is ConversionException ->
                        ConverterState(link = old.link, format = format, problem = error.problem, problemDetail = error.detail)
                    error != null -> ConverterState(link = old.link, format = format, problem = Problem.UNKNOWN, problemDetail = error.message)
                    else -> ConverterState(format = format, song = result.getOrThrow(), videoId = video)
                }
            }
            result.getOrNull()?.takeIf { !cancelled }?.let { file ->
                val alike = runCatching { app.songs.onPhone(app.songs.read(file)) }.getOrNull()
                _state.update { if (it.song == file) it.copy(alike = alike) else it }
            }
            if (result.isSuccess) converter.updateIfDue()
        }.invokeOnCompletion { app.converting.compareAndSet(stop, null) }
    }

    /** Returns false if the link isn't a playlist. */
    fun convertPlaylist(): Boolean {
        val link = YouTubeLink.parsePlaylist(_state.value.link) ?: return false
        playlists.start(link, _state.value.format)
        _state.update { ConverterState(format = it.format) }
        return true
    }

    fun onSpotifyChanged(text: String) {
        _spotifyText.value = text.take(MOST_TEXT)
        finder.clear()
    }

    fun findSongs() = find(_spotifyText.value)

    /** A playlist exported as a CSV or text file. */
    fun openList(file: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val text = runCatching {
                app.contentResolver.openInputStream(file)?.use { it.bufferedReader().readText().take(MOST_TEXT) }
            }.getOrNull().orEmpty()
            val name = runCatching {
                app.contentResolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull().orEmpty()
            find(text, name.substringBeforeLast('.').replace('_', ' '))
            // Android refuses if you've left Harmony in the meantime; the search then only runs while it's open.
            runCatching { DownloadService.start(app) }
        }
    }

    fun downloadFound() {
        playlists.start(finder.chosen(), _state.value.format)
        finder.clear()
        _spotifyText.value = ""
    }

    fun cancelPlaylist() = playlists.cancel()

    fun dismissPlaylist() {
        playlists.dismiss()
    }

    fun cancel() {
        val job = currentJob ?: return
        currentJob = null
        viewModelScope.launch(Dispatchers.IO) { converter.cancel(job) }
    }

    fun save(destination: Uri) = save {
        converter.save(it, destination)
        null
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    fun saveToLibrary() {
        val video = _state.value.videoId
        save { file -> converter.saveToLibrary(file).also { if (video != null) app.youTube.remember(video, it) } }
    }

    fun downloadAlike() = playlists.startAlike()

    private fun save(store: (File) -> Song?) {
        val song = _state.value.song ?: return
        if (_state.value.busy) return
        _state.update { it.copy(step = Step.SAVING, progress = null, problem = null, problemDetail = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching { store(song) }
            if (result.isSuccess) converter.discard()
            _state.update {
                if (result.isSuccess) ConverterState(format = it.format, savedName = song.nameWithoutExtension, savedSong = result.getOrNull())
                else it.copy(step = null, problem = Problem.SAVE, problemDetail = result.exceptionOrNull()?.message)
            }
        }
    }

    /** Android's Files app is missing or switched off. */
    fun onNoSaveScreen() = _state.update { it.copy(problem = Problem.NO_SAVE_SCREEN, problemDetail = null) }

    fun discard() {
        converter.discard()
        _state.update { ConverterState(format = it.format) }
    }

    private companion object {
        /** Plenty for a thousand songs with every detail Spotify exports. */
        const val MOST_TEXT = 2_000_000
    }

    override fun onCleared() {
        // The process map inside the library is thread-safe, and this must run even as the scope ends.
        currentJob?.let { job -> Thread { converter.cancel(job) }.start() }
    }
}
