package app.mymusic.player

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder

/**
 * Shuffles by really rearranging the queue, so the queue screen shows what comes next and added songs keep their turn.
 * The player's own shuffle would put added songs in random places.
 */
@OptIn(UnstableApi::class)
class Shuffler(private val player: ExoPlayer) : Player.Listener {
    /** Song ids from before shuffling. */
    private var original = emptyList<String>()

    init {
        player.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(0))
    }

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
        val items = List(player.mediaItemCount, player::getMediaItemAt)
        val current = player.currentMediaItemIndex
        val before = original
        original = if (shuffleModeEnabled) items.map { it.mediaId } else emptyList()
        if (current !in items.indices) return
        val arranged = if (shuffleModeEnabled) {
            QueueOrder.shuffled(items, current, added = MediaItem::isAdded)
        } else {
            QueueOrder.restored(items, current, before, MediaItem::mediaId, MediaItem::isAdded)
        }
        // The playing song isn't touched, so the music doesn't stop.
        player.removeMediaItems(current + 1, items.size)
        player.removeMediaItems(0, current)
        player.addMediaItems(arranged.after)
        player.addMediaItems(0, arranged.before)
    }
}
