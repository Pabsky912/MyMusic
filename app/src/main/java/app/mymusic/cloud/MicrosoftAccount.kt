package app.mymusic.cloud

import android.content.Context
import androidx.core.content.edit
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.IOException
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Signs in to a personal Microsoft account in the phone's own browser, with permission only to read files. */
class MicrosoftAccount(context: Context, private val http: Http = RealHttp, private val now: () -> Long = System::currentTimeMillis) {
    private val prefs = context.getSharedPreferences("cloud", Context.MODE_PRIVATE)
    private val secrets = Secrets(context)
    private val returnAddress by lazy { AppIdentity(context).returnAddress }
    private var access: String? = null
    private var accessEnds = 0L

    /** The number Microsoft gives the owner's copy of Harmony. It isn't a secret. */
    var appId: String?
        get() = prefs.getString("microsoft_app", null)
        set(value) {
            if (value != appId) signOut()
            prefs.edit { putString("microsoft_app", value) }
        }

    val isSignedIn get() = appId != null && secrets.has(REFRESH)

    /** The address of Microsoft's sign-in page. The browser comes back with an answer for [finishSignIn]. */
    @Synchronized
    @Throws(IOException::class)
    fun startSignIn(): String {
        val app = appId ?: throw CloudException(CloudProblem.SETUP)
        val state = random()
        val verifier = random()
        // Kept on the phone, because Android may close Harmony while the browser is open.
        secrets.write(PENDING, "$state $verifier")
        return "$LOGIN/authorize?" + mapOf(
            "client_id" to app,
            "redirect_uri" to returnAddress,
            "response_type" to "code",
            "response_mode" to "query",
            "scope" to SCOPE,
            "prompt" to "select_account",
            "state" to state,
            "code_challenge" to coded(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())),
            "code_challenge_method" to "S256",
        ).map { "${it.key}=${encoded(it.value)}" }.joinToString("&")
    }

    /** Any app or page can open [address], so it only counts if it belongs to the sign-in that was just started. */
    @Synchronized
    @Throws(IOException::class)
    fun finishSignIn(address: String) {
        val app = appId ?: throw CloudException(CloudProblem.SETUP)
        val (state, verifier) = secrets.read(PENDING)?.split(' ') ?: throw CloudException(CloudProblem.SIGN_IN)
        val answer = parameters(address)
        if (answer["state"] != state) throw CloudException(CloudProblem.SIGN_IN)
        secrets.remove(PENDING)
        val code = answer["code"] ?: throw CloudException(
            if (answer["error"] == "access_denied") CloudProblem.SIGN_IN else CloudProblem.SETUP,
            answer["error_description"]?.lineSequence()?.first() ?: answer["error"],
        )
        request(app, mapOf("grant_type" to "authorization_code", "code" to code, "redirect_uri" to returnAddress, "code_verifier" to verifier))
    }

    @Synchronized
    @Throws(IOException::class)
    fun token(fresh: Boolean): String {
        access?.takeIf { !fresh && now() < accessEnds }?.let { return it }
        val app = appId ?: throw CloudException(CloudProblem.SIGN_IN)
        val refresh = secrets.read(REFRESH) ?: throw CloudException(CloudProblem.SIGN_IN)
        return request(app, mapOf("grant_type" to "refresh_token", "refresh_token" to refresh))
    }

    @Synchronized
    fun signOut() {
        access = null
        secrets.remove(REFRESH)
    }

    private fun request(app: String, form: Map<String, String>): String {
        val reply = http.post("$LOGIN/token", mapOf("client_id" to app, "scope" to SCOPE) + form)
        val answer: JsonNode = runCatching { ObjectMapper().readTree(reply.body) }.getOrNull() ?: throw CloudException(CloudProblem.OTHER, "Error ${reply.code}")
        val token = answer.path("access_token").asText("")
        if (reply.code != 200 || token.isEmpty()) {
            val detail = answer.path("error_description").asText("").lineSequence().first().ifEmpty { "Error ${reply.code}" }
            when (answer.path("error").asText("")) {
                // Signed out, or unused for 90 days. Straight after signing in, it means something in the setup is wrong.
                "invalid_grant", "interaction_required" -> {
                    if ("code" in form) throw CloudException(CloudProblem.SETUP, detail)
                    signOut()
                    throw CloudException(CloudProblem.SIGN_IN)
                }
                "invalid_client", "unauthorized_client", "invalid_request" -> throw CloudException(CloudProblem.SETUP, detail)
                else -> throw CloudException(CloudProblem.OTHER, detail)
            }
        }
        access = token
        accessEnds = now() + (answer.path("expires_in").asLong(0) - 120) * 1000
        // Microsoft sends a new one each time.
        answer.path("refresh_token").asText("").ifEmpty { null }?.let { secrets.write(REFRESH, it) }
        return token
    }

    companion object {
        private const val LOGIN = "https://login.microsoftonline.com/consumers/oauth2/v2.0"
        private const val SCOPE = "offline_access https://graph.microsoft.com/Files.Read"
        private const val REFRESH = "microsoft"
        private const val PENDING = "microsoft_pending"

        private fun random() = coded(ByteArray(32).also(SecureRandom()::nextBytes))

        private fun coded(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        internal fun parameters(address: String): Map<String, String> =
            address.substringAfter('?', "").substringBefore('#').split('&').filter { '=' in it }.associate {
                it.substringBefore('=') to runCatching { URLDecoder.decode(it.substringAfter('='), "UTF-8") }.getOrDefault("")
            }
    }
}
