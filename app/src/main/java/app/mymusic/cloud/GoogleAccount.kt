package app.mymusic.cloud

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Asks Android's Google services for permission to read Google Drive. They keep the sign-in; Harmony only gets a one-hour pass. */
class GoogleAccount(context: Context) {
    private val prefs = context.getSharedPreferences("cloud", Context.MODE_PRIVATE)
    private val client by lazy { Identity.getAuthorizationClient(context) }
    private val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.readonly"))).build()
    private var access: String? = null
    private var accessEnds = 0L

    var isSignedIn: Boolean
        get() = prefs.getBoolean("google", false)
        private set(value) = prefs.edit { putBoolean("google", value) }

    /** Returns Google's question to show you, or null if you've already allowed it. */
    @Throws(IOException::class)
    fun signIn(): PendingIntent? {
        val result = wait(client.authorize(request))
        if (result.hasResolution()) return result.pendingIntent
        accept(result)
        return null
    }

    /** Your answer to Google's question. */
    @Throws(IOException::class)
    fun finishSignIn(answer: Intent?) {
        accept(try {
            client.getAuthorizationResultFromIntent(answer)
        } catch (e: ApiException) {
            throw problem(e)
        })
    }

    @Synchronized
    @Throws(IOException::class)
    fun token(fresh: Boolean): String {
        if (!isSignedIn) throw CloudException(CloudProblem.SIGN_IN)
        access?.let {
            if (!fresh && System.currentTimeMillis() < accessEnds) return it
            if (fresh) runCatching { wait(client.clearToken(ClearTokenRequest.builder().setToken(it).build())) }
        }
        val result = wait(client.authorize(request))
        if (result.hasResolution()) throw CloudException(CloudProblem.SIGN_IN)
        return accept(result)
    }

    @Synchronized
    fun signOut() {
        isSignedIn = false
        access = null
    }

    @Synchronized
    private fun accept(result: AuthorizationResult): String {
        val token = result.accessToken ?: throw CloudException(CloudProblem.SIGN_IN)
        access = token
        // Google's services hand out a token that may be part used, so ask them again now and then.
        accessEnds = System.currentTimeMillis() + 10 * 60_000
        isSignedIn = true
        return token
    }

    private fun <T> wait(task: Task<T>): T = try {
        Tasks.await(task, 30, TimeUnit.SECONDS)
    } catch (e: ExecutionException) {
        throw (e.cause as? ApiException)?.let(::problem) ?: CloudException(CloudProblem.OTHER, e.cause?.message)
    } catch (_: TimeoutException) {
        throw CloudException(CloudProblem.NETWORK)
    }

    private fun problem(e: ApiException) = when (e.statusCode) {
        // Google reports an app it doesn't know in several ways.
        in setOf(CommonStatusCodes.CANCELED, CommonStatusCodes.INTERNAL_ERROR).filter { "eveloper console" in e.message.orEmpty() } ->
            CloudException(CloudProblem.SETUP, e.message)
        CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT -> CloudException(CloudProblem.NETWORK)
        CommonStatusCodes.CANCELED, CommonStatusCodes.SIGN_IN_REQUIRED -> CloudException(CloudProblem.SIGN_IN)
        CommonStatusCodes.DEVELOPER_ERROR -> CloudException(CloudProblem.SETUP, "Google error ${e.statusCode}")
        else -> CloudException(CloudProblem.OTHER, "Google: ${e.message}")
    }
}
