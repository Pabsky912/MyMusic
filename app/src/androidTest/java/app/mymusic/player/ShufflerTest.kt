package app.mymusic.player

import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The queue inside a real player. Nothing is played. */
@RunWith(AndroidJUnit4::class)
@OptIn(UnstableApi::class)
class ShufflerTest {
    private fun song(id: String, added: Boolean = false) = MediaItem.Builder().setMediaId(id).setUri("content://none/$id")
        .setMediaMetadata(MediaMetadata.Builder().setExtras(Bundle().apply { putBoolean("added", added) }).build()).build()

    @Test
    fun shufflesTheRestAndPutsItBack() = InstrumentationRegistry.getInstrumentation().runOnMainSync {
        val player = ExoPlayer.Builder(InstrumentationRegistry.getInstrumentation().targetContext).build()
        try {
            player.addListener(Shuffler(player))
            fun ids() = List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }
            val album = (1..30).map { "song $it" }
            player.setMediaItems(album.map { song(it) }, 4, 0)
            player.addMediaItem(5, song("mine", added = true))

            player.shuffleModeEnabled = true
            assertEquals("song 5", player.currentMediaItem?.mediaId)
            assertEquals(listOf("song 5", "mine"), ids().take(2))
            assertNotEquals(album, ids() - "mine")
            assertEquals("The player follows the list", 1, player.nextMediaItemIndex)

            player.seekToNextMediaItem()
            player.seekToNextMediaItem()
            val now = player.currentMediaItem?.mediaId
            player.shuffleModeEnabled = false
            assertEquals(now, player.currentMediaItem?.mediaId)
            assertEquals(album, ids() - "mine")
        } finally {
            player.release()
        }
    }
}
