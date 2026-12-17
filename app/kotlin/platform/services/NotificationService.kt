package com.winlator.cmod.services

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
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.core.GameSession
import com.winlator.cmod.steam.SteamService
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        ensureChannel()
        startForeground(MainActivity.NOTIFICATION_ID, buildNotification(sessionMode))
        running = true
        return START_NOT_STICKY
    }

    private fun buildNotification(session: Boolean): Notification {
        val open = if (session) {
            Intent(this, XServerDisplayActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        } else {
            (packageManager.getLaunchIntentForPackage(packageName) ?: Intent(this, MainActivity::class.java))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        val pendingFlags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val openPendingIntent = PendingIntent.getActivity(this, if (session) 1 else 0, open, pendingFlags)
        val exitIntent = Intent(this, NotificationService::class.java).setAction(ACTION_EXIT)
        val exitPendingIntent = PendingIntent.getService(this, 2, exitIntent, pendingFlags)

        return NotificationCompat.Builder(this, MainActivity.NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(if (session) R.drawable.ic_stat_settings else R.drawable.winlator_mark)
            .setContentTitle("WinLite")
            .setContentText("WinLite is running, do not kill or swipe this notification")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPendingIntent)
            .addAction(R.drawable.ic_sidebar_power, "Exit", exitPendingIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .build()
    }

    private fun exitApplication() {
        if (!exiting.compareAndSet(false, true)) return
        if (sessionMode && XServerDisplayActivity.requestQuit()) return

        // Stopping Wine can wait for guest processes.
        serviceScope.launch {
            if (withContext(Dispatchers.IO) { GameSession.stopOrphanedGuest() }) {
                try {
                    SteamService.shutdown(this@NotificationService)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    running = false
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

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(MainActivity.NOTIFICATION_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            MainActivity.NOTIFICATION_CHANNEL_ID, "WinLite", NotificationManager.IMPORTANCE_LOW,
        )
        channel.description = "WinLite XServer Messages"
        manager.createNotificationChannel(channel)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        SteamService.shutdown(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        running = false
        Process.killProcess(Process.myPid())
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
        running = false
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val EXTRA_SESSION = "session"
        private const val ACTION_EXIT = "com.winlator.cmod.action.EXIT"

        @Volatile private var running = false
        @Volatile private var sessionMode = false

        @JvmStatic fun isRunning(): Boolean = running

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
