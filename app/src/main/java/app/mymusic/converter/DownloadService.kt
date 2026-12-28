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
import app.mymusic.MyMusicApp
import app.mymusic.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** Keeps a playlist downloading with the screen off, and shows how far it has got. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val downloader by lazy { (application as MyMusicApp).playlists }
    private var watching: Job? = null
    private lateinit var wakeLock: PowerManager.WakeLock

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL, getString(R.string.downloads), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Harmony:playlist")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL) downloader.cancel()
        ServiceCompat.startForeground(this, NOTIFICATION, notification(downloader.state.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (watching?.isActive != true) {
            wakeLock.acquire(TimeUnit.HOURS.toMillis(6))
            watching = scope.launch {
                downloader.state.transformWhile {
                    emit(it)
                    it.running
                }.collect { getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(it)) }
                // Leaves the result showing, but lets you swipe it away.
                ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_DETACH)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15 and newer limit background downloads to six hours a day. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        downloader.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    private fun notification(state: PlaylistState): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(state.title.ifEmpty { getString(R.string.playlist_reading) })
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(state.running)
        if (state.running) {
            val cancel = PendingIntent.getService(
                this, 1, Intent(this, DownloadService::class.java).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE,
            )
            builder.setProgress(state.total, state.done, state.total == 0).addAction(0, getString(R.string.cancel), cancel)
            if (state.total > 0) builder.setContentText(getString(R.string.playlist_progress, state.done, state.total))
        } else if (state.total > 0) {
            builder.setContentText(getString(R.string.playlist_saved, state.saved + state.skipped, state.total))
        } else {
            builder.setContentTitle(getString(R.string.playlist_stopped))
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION = 2001
        private const val CANCEL = "app.mymusic.CANCEL_PLAYLIST"

        /** Call from a visible screen; Android doesn't allow it from the background. */
        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
    }
}
