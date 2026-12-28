package app.mymusic.converter

import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.mymusic.HarmonyApp
import app.mymusic.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadServiceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as HarmonyApp
    private val notifications = app.getSystemService(NotificationManager::class.java)

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!check()) {
            assertTrue(what, System.currentTimeMillis() < end)
            Thread.sleep(100)
        }
    }

    private fun shown() = notifications.activeNotifications.firstOrNull { it.id == 2001 }?.notification

    @Test
    fun keepsAConversionGoingAndStopsAfterwards() {
        app.converter.discard()
        var cancelled = false
        app.converting.value = { cancelled = true }
        DownloadService.start(app)
        waitFor("The notification appears") { shown() != null }
        assertEquals(app.getString(R.string.convert_running), shown()!!.extras.getString("android.title"))
        Thread.sleep(3_000)
        assertTrue("Still going", shown() != null)
        shown()!!.actions.single().actionIntent.send()
        waitFor("Cancel reaches the conversion") { cancelled }
        app.converting.value = null
        waitFor("Goes away when there's nothing left to show") { shown() == null }
    }
}
