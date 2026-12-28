package app.mymusic.cloud

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.mymusic.library.Song
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The parts of the cloud code that need a real phone. Microsoft's answers are made up; nothing goes online. */
@RunWith(AndroidJUnit4::class)
class CloudOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val posted = mutableListOf<Map<String, String>>()
    private var reply = Reply(200, """{"access_token":"access","refresh_token":"refresh","expires_in":3600}""")
    private var now = 0L
    private val http = object : Http {
        override fun get(url: String, headers: Map<String, String>) = throw AssertionError()

        override fun post(url: String, form: Map<String, String>): Reply {
            posted += form
            return reply
        }
    }
    private val account = MicrosoftAccount(context, http) { now }
    private var ran = false

    @Before
    fun leaveARealSignInAlone() {
        assumeFalse(account.isSignedIn)
        ran = true
        account.appId = "0a1b2c3d-0000-4444-8888-0123456789ab"
    }

    @After
    fun signOut() {
        if (ran) account.appId = null
    }

    private fun answerTo(page: String, extra: String) =
        "${AppIdentity(context).returnAddress}?state=${MicrosoftAccount.parameters(page)["state"]}&$extra"

    @Test
    fun signsInToMicrosoft() {
        val page = account.startSignIn()
        val asked = MicrosoftAccount.parameters(page)
        assertTrue(page.startsWith("https://login.microsoftonline.com/consumers/"))
        assertEquals("S256", asked["code_challenge_method"])
        assertEquals("offline_access https://graph.microsoft.com/Files.Read", asked["scope"])

        // Android may have restarted the app, so a new account must be able to finish.
        val later = MicrosoftAccount(context, http) { now }
        later.finishSignIn(answerTo(page, "code=secret"))
        assertEquals("secret", posted.single()["code"])
        assertEquals(asked["redirect_uri"], posted.single()["redirect_uri"])
        assertTrue(later.isSignedIn)
        assertEquals("access", later.token(fresh = false))
        assertEquals(1, posted.size)
        now += 3_600_000
        later.token(fresh = false)
        assertEquals("refresh", posted.last()["refresh_token"])

        val stored = context.getSharedPreferences("secrets", 0).all.values
        assertFalse("Must be encrypted", stored.any { "refresh" in it.toString() })

        reply = Reply(400, """{"error":"invalid_grant"}""")
        assertEquals(CloudProblem.SIGN_IN, problem { later.token(fresh = true) })
        assertFalse(later.isSignedIn)
    }

    @Test
    fun ignoresAnswersNobodyAskedFor() {
        account.startSignIn()
        assertEquals(CloudProblem.SIGN_IN, problem { account.finishSignIn("msauth://app.mymusic/x?state=wrong&code=evil") })
        assertTrue(posted.isEmpty())
    }

    @Test
    fun reportsAnUnfinishedSetup() {
        val page = account.startSignIn()
        assertEquals(CloudProblem.SETUP, problem { account.finishSignIn(answerTo(page, "error=invalid_request")) })
    }

    @Test
    fun explainsARefusedSetup() {
        val page = account.startSignIn()
        reply = Reply(400, """{"error":"invalid_grant","error_description":"AADSTS: The address doesn't match\nMore"}""")
        assertEquals(CloudProblem.SETUP, problem { account.finishSignIn(answerTo(page, "code=secret")) })
        assertFalse(account.isSignedIn)
    }

    @Test
    fun matchesTheFingerprintGivenToMicrosoftAndGoogle() {
        val identity = AppIdentity(context)
        assertEquals(20, identity.fingerprint.split(":").size)
        assertEquals("msauth://app.mymusic/${Uri.encode(identity.signatureHash)}", identity.returnAddress)
    }

    @Test
    fun sortsSongsFromACloudFolder() {
        val contents = Clouds.arrange(
            Cloud.ONEDRIVE,
            listOf(CloudItem("A!10", "10 b.mp3", false), CloudItem("A!2", "2 a.mp3", false), CloudItem("x", "cover.jpg", false, "image/jpeg"), CloudItem("f", "CD", true), CloudItem("f", "CD link", true)),
        )
        assertEquals(listOf("2 a", "10 b"), contents.songs.map(Song::title))
        assertEquals("A!2", contents.songs[0].uri.lastPathSegment)
        assertEquals(Cloud.ONEDRIVE, Clouds.cloudOf(contents.songs[0].uri))
        assertEquals(Cloud.ONEDRIVE, Clouds.cloudOf(contents.folders.single()))
        assertNull(Clouds.cloudOf(Uri.parse("content://media/1")))
    }

    private fun problem(run: () -> Unit): CloudProblem? = try {
        run()
        null
    } catch (e: CloudException) {
        e.problem
    }
}
