package app.mymusic.converter

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mymusic.MyMusicApp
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
    val step: Step? = null,
    val progress: Float? = null,
    val song: File? = null,
    val savedName: String? = null,
    val problem: Problem? = null,
    val problemDetail: String? = null,
) {
    val busy get() = step != null
}

class ConverterViewModel(app: Application) : AndroidViewModel(app) {
    private val converter = (app as MyMusicApp).converter
    private val _state = MutableStateFlow(ConverterState(song = converter.pendingSong()))
    val state = _state.asStateFlow()

    @Volatile private var currentJob: String? = null

    fun onLinkChanged(link: String) = _state.update { it.copy(link = link, problem = null, problemDetail = null, savedName = null) }

    /** A link shared from another app is filled in, never started: you decide when to convert. */
    fun onLinkShared(text: String) {
        if (!_state.value.busy) onLinkChanged(YouTubeLink.parse(text) ?: text.take(500))
    }

    fun convert() {
        if (_state.value.busy) return
        val link = YouTubeLink.parse(_state.value.link)
        if (link == null) {
            _state.update { it.copy(problem = Problem.BAD_LINK, problemDetail = null) }
            return
        }
        val job = UUID.randomUUID().toString()
        currentJob = job
        _state.update { ConverterState(link = it.link, step = Step.PREPARING) }
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                converter.convert(link, job, isCancelled = { currentJob != job }) { step, progress ->
                    _state.update { if (currentJob == job) it.copy(step = step, progress = progress) else it }
                }
            }
            val cancelled = currentJob != job
            if (cancelled) converter.discard()
            _state.update { old ->
                val error = result.exceptionOrNull()
                when {
                    cancelled || error is YoutubeDL.CanceledException -> ConverterState(link = old.link)
                    error is ConversionException ->
                        ConverterState(link = old.link, problem = error.problem, problemDetail = error.detail)
                    error != null -> ConverterState(link = old.link, problem = Problem.UNKNOWN, problemDetail = error.message)
                    else -> ConverterState(song = result.getOrThrow())
                }
            }
        }
    }

    fun cancel() {
        val job = currentJob ?: return
        currentJob = null
        viewModelScope.launch(Dispatchers.IO) { converter.cancel(job) }
    }

    fun save(destination: Uri) {
        val song = _state.value.song ?: return
        if (_state.value.busy) return
        _state.update { it.copy(step = Step.SAVING, progress = null, problem = null, problemDetail = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching { converter.save(song, destination) }
            if (result.isSuccess) converter.discard()
            _state.update {
                if (result.isSuccess) ConverterState(savedName = song.nameWithoutExtension)
                else it.copy(step = null, problem = Problem.SAVE, problemDetail = result.exceptionOrNull()?.message)
            }
        }
    }

    fun discard() {
        converter.discard()
        _state.value = ConverterState()
    }

    override fun onCleared() {
        // The process map inside the library is thread-safe, and this must run even as the scope ends.
        currentJob?.let { job -> Thread { converter.cancel(job) }.start() }
    }
}
