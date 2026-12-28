package app.mymusic.player

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.mymusic.MainActivity
import app.mymusic.HarmonyApp
import app.mymusic.cloud.CloudDataSource
import app.mymusic.cloud.CloudException
import app.mymusic.cloud.CloudProblem
import app.mymusic.cloud.Clouds
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** Keeps music playing with the screen off, and provides the notification and lock screen controls. */
class PlayerService : MediaSessionService() {
    private var session: MediaSession? = null

    @androidx.annotation.OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val music = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(CloudDataSource.Factory(this, (application as HarmonyApp).clouds)))
            // Pauses for calls and other apps, and when headphones are unplugged.
            .setAudioAttributes(music, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            // Also keeps Wi-Fi awake while a cloud song plays with the screen off.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(SkipBroken(player))
        player.addListener(Shuffler(player))
        val openApp = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, player).setSessionActivity(openApp).setCallback(OwnSongsOnly).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    /** Song addresses travel as the media id. Only files Android gave us access to and songs in your cloud drives are played. */
    private object OwnSongsOnly : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = Futures.immediateFuture(
            mediaItems.filter { it.mediaId.startsWith("${ContentResolver.SCHEME_CONTENT}://") || Clouds.cloudOf(Uri.parse(it.mediaId)) != null }
                .map { it.buildUpon().setUri(it.mediaId).build() },
        )
    }

    /** Moves past a missing or damaged song, but stops if nothing in the queue works. */
    private class SkipBroken(private val player: Player) : Player.Listener {
        private var failures = 0
        private val noInternet = setOf(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
        private val stopping = setOf(CloudProblem.NETWORK, CloudProblem.SIGN_IN, CloudProblem.SETUP, CloudProblem.GOOGLE_API_OFF)

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) failures = 0
        }

        /** After an error the player is stopped, and skipping alone would change the song without playing it. */
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && player.playbackState == Player.STATE_IDLE) player.prepare()
        }

        override fun onPlayerError(error: PlaybackException) {
            // Without internet or a sign-in, the next cloud song would fail too.
            val offline = error.errorCode in noInternet || generateSequence<Throwable>(error) { it.cause }.any { it is CloudException && it.problem in stopping }
            if (offline) return
            failures++
            if (failures < player.mediaItemCount && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
            }
        }
    }
}
