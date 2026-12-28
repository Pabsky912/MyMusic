package app.mymusic.cloud

import android.app.Application
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mymusic.HarmonyApp
import app.mymusic.library.Folder
import app.mymusic.library.FolderContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

data class CloudState(
    /** Null while choosing between them. */
    val cloud: Cloud? = null,
    val signedIn: Boolean = false,
    /** Shows how to set up Harmony at Microsoft or Google. */
    val settingUp: Boolean = false,
    /** From the top of the drive down to the open folder. */
    val path: List<Folder> = emptyList(),
    val contents: FolderContents? = null,
    val loading: Boolean = false,
    val problem: CloudProblem? = null,
    val problemDetail: String? = null,
    /** Signing in again for an album, so there's nothing to choose afterwards. */
    val onlySignIn: Boolean = false,
    /** Google's own question, waiting to be shown. */
    val question: PendingIntent? = null,
)

/** Signing in to a cloud drive and picking a folder from it. */
class CloudViewModel(private val app: Application) : AndroidViewModel(app) {
    private val clouds = (app as HarmonyApp).clouds
    val identity by lazy { AppIdentity(app) }
    val appId get() = clouds.microsoft.appId

    /** Null while closed. */
    private val _state = MutableStateFlow<CloudState?>(null)
    val state = _state.asStateFlow()
    private var job: Job? = null

    fun open() {
        _state.value = CloudState()
    }

    fun openToSignIn(cloud: Cloud) {
        _state.value = CloudState(cloud, onlySignIn = true)
    }

    fun close() {
        job?.cancel()
        _state.value = null
    }

    fun isSignedIn(cloud: Cloud) = clouds.isSignedIn(cloud)

    fun choose(cloud: Cloud) {
        _state.value = CloudState(cloud, signedIn = clouds.isSignedIn(cloud))
        if (clouds.isSignedIn(cloud)) load(listOf(Clouds.top(cloud)))
    }

    fun showSetup(show: Boolean) = _state.update { it?.copy(settingUp = show, problem = null) }

    /** False if that isn't what Microsoft's numbers look like. */
    fun saveAppId(text: String): Boolean {
        val id = appIdIn(text) ?: return false
        clouds.microsoft.appId = id
        showSetup(false)
        return true
    }

    fun signIn() {
        val cloud = _state.value?.cloud ?: return
        if (cloud == Cloud.ONEDRIVE && appId == null) return showSetup(true)
        work {
            if (cloud == Cloud.ONEDRIVE) {
                val page = withContext(Dispatchers.IO) { clouds.microsoft.startSignIn() }
                _state.update { it?.copy(loading = false) }
                try {
                    app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: ActivityNotFoundException) {
                    throw CloudException(CloudProblem.OTHER, "No browser")
                }
            } else {
                val question = withContext(Dispatchers.IO) { clouds.google.signIn() }
                if (question == null) signedIn(cloud) else _state.update { it?.copy(question = question, loading = false) }
            }
        }
    }

    fun onQuestionShown() = _state.update { it?.copy(question = null) }

    fun onGoogleAnswer(answer: Intent?) = work {
        withContext(Dispatchers.IO) { clouds.google.finishSignIn(answer) }
        signedIn(Cloud.GOOGLE_DRIVE)
    }

    /** The browser has come back from Microsoft's page. */
    fun onMicrosoftAnswer(address: Uri) {
        // Android may have closed Harmony in the meantime.
        if (_state.value?.cloud != Cloud.ONEDRIVE) _state.value = CloudState(Cloud.ONEDRIVE)
        work {
            withContext(Dispatchers.IO) { clouds.microsoft.finishSignIn(address.toString()) }
            signedIn(Cloud.ONEDRIVE)
        }
    }

    fun signOut() {
        val cloud = _state.value?.cloud ?: return
        job?.cancel()
        clouds.signOut(cloud)
        getApplication<HarmonyApp>().songs.forget(cloud)
        _state.value = CloudState(cloud)
    }

    fun openFolder(folder: Folder) = load(_state.value?.path.orEmpty() + folder)

    fun retry() = load(_state.value?.path.orEmpty())

    fun back() {
        val state = _state.value ?: return
        job?.cancel()
        when {
            state.settingUp -> showSetup(false)
            state.path.size > 1 -> load(state.path.dropLast(1))
            state.cloud != null && !state.onlySignIn -> open()
            else -> close()
        }
    }

    private fun signedIn(cloud: Cloud) {
        if (_state.value?.onlySignIn == true) _state.value = null else choose(cloud)
    }

    private fun load(path: List<Folder>) {
        val folder = path.lastOrNull() ?: return
        _state.update { it?.copy(path = path, contents = null) }
        work {
            val contents = withContext(Dispatchers.IO) { clouds.contents(folder) }
            _state.update { it?.copy(contents = contents, loading = false) }
        }
    }

    private fun work(run: suspend () -> Unit) {
        job?.cancel()
        _state.update { it?.copy(loading = true, problem = null, problemDetail = null) }
        job = viewModelScope.launch {
            try {
                run()
            } catch (e: IOException) {
                val problem = (e as? CloudException)?.problem ?: CloudProblem.OTHER
                _state.update {
                    it?.copy(loading = false, problem = problem, problemDetail = e.message, signedIn = it.signedIn && problem != CloudProblem.SIGN_IN)
                }
            }
        }
    }

    companion object {
        private val id = Regex("[0-9a-fA-F]{8}-([0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")

        /** Microsoft's page shows it among other text, so extra words don't matter. */
        internal fun appIdIn(text: String): String? = id.find(text)?.value?.lowercase()
    }
}
