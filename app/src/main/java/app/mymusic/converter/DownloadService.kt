package app.mymusic.converter

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.mymusic.MainActivity
import app.mymusic.HarmonyApp
import app.mymusic.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** Keeps downloads, conversions and searches going with the screen off, and shows how far they've got. */
class DownloadService : Service() {
    private enum class Kind { PLAYLIST, SEARCH, SONG }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val app get() = application as HarmonyApp
    private var watching: Job? = null
    private var newestStart = 0
    private lateinit var wakeLock: PowerManager.WakeLock

    /** What's running now, or ran last. A search can turn into a playlist. */
    private var latest: Kind? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL, getString(R.string.downloads), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Harmony:downloads")
        wakeLock.setReferenceCounted(false)
    }

    private fun running(): Kind? = when {
        app.playlists.state.value.running -> Kind.PLAYLIST
        app.finder.state.value.running -> Kind.SEARCH
        app.converting.value != null -> Kind.SONG
        else -> null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        newestStart = startId
        if (intent?.action == CANCEL) cancelAll()
        running()?.let { latest = it }
        ServiceCompat.startForeground(this, NOTIFICATION, progress(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (watching?.isActive != true) {
            wakeLock.acquire(TimeUnit.HOURS.toMillis(6))
            watching = scope.launch {
                merge(app.playlists.state, app.finder.state, app.converting).transformWhile {
                    emit(Unit)
                    running() != null
                }.collect {
                    val now = running() ?: return@collect
                    latest = now
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION, progress())
                }
                finish()
            }
        }
        return START_NOT_STICKY
    }

    /** Leaves the result showing, if there is one, but lets you swipe it away. */
    private fun finish() {
        val result = result()
        if (result != null) getSystemService(NotificationManager::class.java).notify(NOTIFICATION, result)
        ServiceCompat.stopForeground(this, if (result != null) ServiceCompat.STOP_FOREGROUND_DETACH else ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (wakeLock.isHeld) wakeLock.release()
        // Does nothing if something else was started in the meantime.
        stopSelf(newestStart)
    }

    private fun cancelAll() {
        app.playlists.cancel()
        app.finder.cancel()
        app.converting.value?.invoke()
    }

    /** Android 15 and newer limit background downloads to six hours a day. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        cancelAll()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    private fun builder(title: String) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_download)
        .setContentTitle(title)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .setOnlyAlertOnce(true)

    private fun progress(): Notification {
        val playlist = app.playlists.state.value
        val search = app.finder.state.value
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, DownloadService::class.java).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = when (latest) {
            Kind.SEARCH -> builder(search.name.ifEmpty { getString(R.string.spotify_reading) })
                .setProgress(search.total, search.done, search.total == 0)
                .setContentText(if (search.total > 0) getString(R.string.spotify_searching, search.done, search.total) else null)
            Kind.SONG -> builder(getString(R.string.convert_running)).setProgress(0, 0, true)
            else -> builder(playlist.title.ifEmpty { getString(R.string.playlist_reading) })
                .setProgress(playlist.total, playlist.done, playlist.total == 0)
                .setContentText(if (playlist.total > 0) getString(R.string.playlist_progress, playlist.done, playlist.total) else null)
        }
        return builder.setOngoing(true).addAction(0, getString(R.string.cancel), cancel).build()
    }

    private fun result(): Notification? {
        val playlist = app.playlists.state.value
        val search = app.finder.state.value
        val toCheck = search.found.size.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.finder_check, it, it) }
        return when (latest) {
            Kind.PLAYLIST -> if (playlist.total > 0) {
                val saved = getString(R.string.playlist_saved, playlist.saved + playlist.skipped, playlist.total)
                builder(playlist.title).setContentText(listOfNotNull(saved, toCheck).joinToString(" "))
            } else builder(getString(R.string.playlist_stopped))
            Kind.SEARCH -> if (toCheck != null) builder(search.name.ifEmpty { getString(R.string.review_title) }).setContentText(toCheck)
            else if (search.problem != null) builder(getString(R.string.playlist_stopped)) else null
            Kind.SONG -> if (app.converter.pendingSong() != null) builder(getString(R.string.convert_ready)) else null
            null -> null
        }?.setAutoCancel(true)?.build()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION = 2001
        private const val CANCEL = "app.mymusic.CANCEL_PLAYLIST"

        /** Call from a visible screen; Android doesn't allow it from the background. */
        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
    }
}
