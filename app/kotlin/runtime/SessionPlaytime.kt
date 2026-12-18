package com.winlite.runtime

import android.content.Context
import android.os.Handler
import android.os.SystemClock

/** Records foreground play time on the activity's main thread. */
internal class SessionPlaytime(context: Context, private val handler: Handler, shortcutName: String?) {
    private val preferences = context.getSharedPreferences("playtime_stats", Context.MODE_PRIVATE)
    private val playtimeKey = "${shortcutName}_playtime"
    private val playCountKey = "${shortcutName}_play_count"
    private var lastSaveTime: Long? = null

    private val savePeriodically = object : Runnable {
        override fun run() {
            if (lastSaveTime == null) return
            saveElapsedTime()
            if (lastSaveTime != null) handler.postDelayed(this, SAVE_INTERVAL_MS)
        }
    }

    fun recordLaunch() {
        preferences.edit().putInt(playCountKey, preferences.getInt(playCountKey, 0) + 1).apply()
    }

    fun start() {
        if (lastSaveTime != null) return
        lastSaveTime = SystemClock.elapsedRealtime()
        handler.postDelayed(savePeriodically, SAVE_INTERVAL_MS)
    }

    fun stop() {
        handler.removeCallbacks(savePeriodically)
        val start = lastSaveTime ?: return
        lastSaveTime = null
        addPlaytime(SystemClock.elapsedRealtime() - start)
    }

    private fun saveElapsedTime() {
        val start = lastSaveTime ?: return
        val now = SystemClock.elapsedRealtime()
        lastSaveTime = now
        addPlaytime(now - start)
    }

    private fun addPlaytime(elapsed: Long) {
        if (elapsed <= 0L) return
        val total = preferences.getLong(playtimeKey, 0L) + elapsed
        preferences.edit().putLong(playtimeKey, total).apply()
    }

    private companion object {
        const val SAVE_INTERVAL_MS = 1000L
    }
}
