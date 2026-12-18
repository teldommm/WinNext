package platform.services

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.Process
import androidx.core.app.NotificationCompat
import app.resources.BuildConfig
import app.resources.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import runtime.GameSession
import steam.SteamService
import java.util.concurrent.atomic.AtomicBoolean

interface NotificationHost {
    fun openIntent(session: Boolean): Intent
    fun requestSessionQuit(): Boolean
}

/** Keeps the library or a paused game session in a foreground service. */
class NotificationService : Service() {
    private val exiting = AtomicBoolean()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_EXIT) {
            exitApplication()
            return START_NOT_STICKY
        }
        if (exiting.get()) return START_NOT_STICKY

        // Once a game starts, keep reopening it until the process exits.
        if (intent?.getBooleanExtra(EXTRA_SESSION, false) == true) sessionMode = true
        ensureChannel(this)
        startForeground(NOTIFICATION_ID, buildNotification(sessionMode))
        return START_NOT_STICKY
    }

    private fun buildNotification(session: Boolean): Notification {
        val open = (application as NotificationHost).openIntent(session)
        val pendingFlags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val openPendingIntent = PendingIntent.getActivity(this, if (session) 1 else 0, open, pendingFlags)
        val exitIntent = Intent(this, NotificationService::class.java).setAction(ACTION_EXIT)
        val exitPendingIntent = PendingIntent.getService(this, 2, exitIntent, pendingFlags)

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(if (session) R.drawable.ic_stat_settings else R.drawable.app_mark)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.session_running_notice))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPendingIntent)
            .addAction(R.drawable.ic_sidebar_power, "Exit", exitPendingIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .build()
    }

    private fun exitApplication() {
        if (!exiting.compareAndSet(false, true)) return
        if (sessionMode && (application as NotificationHost).requestSessionQuit()) return

        // Stopping Wine can wait for guest processes.
        serviceScope.launch {
            if (withContext(Dispatchers.IO) { GameSession.stopOrphanedGuest() }) {
                try {
                    SteamService.shutdown(this@NotificationService)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    val manager = getSystemService(ACTIVITY_SERVICE) as ActivityManager?
                    manager?.appTasks?.forEach { it.finishAndRemoveTask() }
                } finally {
                    Process.killProcess(Process.myPid())
                }
            } else {
                exiting.set(false)
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        SteamService.shutdown(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        Process.killProcess(Process.myPid())
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val NOTIFICATION_CHANNEL_ID = "Winlator"
        private const val NOTIFICATION_ID = 100

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID, context.getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW,
            )
            channel.description = context.getString(R.string.session_channel_description)
            manager.createNotificationChannel(channel)
        }

        private const val EXTRA_SESSION = "session"
        private const val ACTION_EXIT = "${BuildConfig.APPLICATION_ID}.action.EXIT"

        @Volatile private var sessionMode = false

        @JvmStatic fun startLibrary(context: Context) = start(context, false)

        @JvmStatic fun startSession(context: Context) = start(context, true)

        private fun start(context: Context, session: Boolean) {
            val intent = Intent(context, NotificationService::class.java).putExtra(EXTRA_SESSION, session)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
                // Starting the service is best effort.
            }
        }
    }
}
