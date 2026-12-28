package app.mymusic.player

import android.app.Application
import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import app.mymusic.library.SavedSongs
import app.mymusic.library.Song
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Plays silent songs in the real player and skips through them. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class SkipOnDeviceTest {
    private val phone = InstrumentationRegistry.getInstrumentation()
    private val context: Context = phone.targetContext
    private val songs = mutableListOf<Song>()
    private lateinit var player: PlayerViewModel

    @Before
    fun saveSongs() {
        val sound = ByteArray(16_000 * 60)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36 + sound.size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            putInt(8_000).putInt(16_000).putShort(2).putShort(16).put("data".toByteArray()).putInt(sound.size)
        }
        for (name in 1..4) {
            val file = File(context.cacheDir, "Test skip $name.wav").apply { writeBytes(header.array() + sound) }
            songs += SavedSongs(context).saveIn("Test skip", file, "audio/x-wav")
            file.delete()
        }
        main { player = PlayerViewModel(context.applicationContext as Application) }
    }

    @After
    fun tidy() {
        main { player.forget(songs.map { it.uri.toString() }.toSet()) }
        songs.forEach { context.contentResolver.delete(it.uri, null, null) }
    }

    private fun main(action: () -> Unit) = phone.runOnMainSync(action)

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 60_000
        while (!check()) {
            assertTrue("$what, but it's ${player.state.value.title}, playing ${player.state.value.playing}", System.currentTimeMillis() < end)
            Thread.sleep(100)
        }
    }

    private fun waitForSong(number: Int) = waitFor("Song $number should play") {
        player.state.value.let { it.songId == songs[number - 1].uri.toString() && it.playing && it.durationMs > 0 }
    }

    private fun start(number: Int) {
        // The player connects in the background.
        waitFor("The player should start") {
            main { player.play(songs, number - 1) }
            Thread.sleep(500)
            player.state.value.songId != null
        }
        waitForSong(number)
    }

    @Test
    fun nextGoesThroughTheWholePlaylistAndRoundToTheTop() {
        start(3)
        assertEquals(listOf("Test skip 4", "Test skip 1", "Test skip 2"), player.queue.value.next.map { it.song.title })
        main { player.next() }
        waitForSong(4)
        main { player.next() }
        waitForSong(1)

        main { player.addToQueue(songs[3]) }
        waitFor("The added song should be next") { player.queue.value.next.first().added }
        main { player.next() }
        waitForSong(4)

        // What the lock screen, headphones and Samsung's Now Bar use.
        val android = context.getSystemService(AudioManager::class.java)
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) android.dispatchMediaKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_MEDIA_NEXT))
        waitForSong(2)
    }

    @Test
    fun shuffleKeepsEverySongInTheQueue() {
        start(2)
        main { player.toggleShuffle() }
        waitFor("Shuffle should be on") { player.state.value.shuffle && player.queue.value.items.size == 4 }
        waitForSong(2)
        assertEquals(songs.map { it.uri }.toSet() - songs[1].uri, player.queue.value.next.map { it.song.uri }.toSet())
        main { player.play(songs, 0) }
        waitFor("The rest should be shuffled behind song 1") { player.state.value.shuffle && player.queue.value.next.size == 3 && player.state.value.songId == songs[0].uri.toString() }
        main { player.toggleShuffle() }
        waitFor("Back in order") { player.queue.value.items.map { it.song.title } == (1..4).map { "Test skip $it" } }
    }
}
