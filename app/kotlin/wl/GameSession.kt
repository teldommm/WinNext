package com.winlator.cmod.core

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

class GameSession private constructor(private val token: Long) {
    private val work = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        // The session owns preparation and finalization even if its activity is destroyed.
        CoroutineScope(Dispatchers.IO).launch {
            for (task in work) {
                try {
                    task()
                } catch (failure: Exception) {
                    Log.e("GameSession", "Session task failed", failure)
                }
            }
        }
    }

    @Synchronized
    fun prepare(task: Runnable) {
        work.trySend { task.run() }
    }

    fun startGuest(launch: Runnable): Boolean {
        if (!nativeCommand(token, START)) return false
        launch.run()
        return nativeCommand(token, STARTED)
    }

    fun setPaused(paused: Boolean) {
        nativeCommand(token, if (paused) PAUSE else RESUME)
    }

    fun requestStop(): Boolean = nativeCommand(token, REQUEST_STOP)

    fun finish(stopComponents: Runnable, save: Runnable, complete: Runnable) {
        finish(stopComponents, save, complete) {}
    }

    @Synchronized
    internal fun finish(
        stopComponents: Runnable,
        save: Runnable,
        complete: Runnable,
        beforeDrain: suspend () -> Unit,
    ) {
        work.trySend {
            try {
                try {
                    beforeDrain()
                } finally {
                    val stopped = try {
                        nativeCommand(token, DRAIN, Thread.currentThread())
                    } finally {
                        stopComponents.run()
                    }
                    if (stopped) save.run()
                }
            } finally {
                nativeCommand(token, RELEASE)
                complete.run()
            }
        }
        work.close()
    }

    companion object {
        private const val START = 0
        private const val STARTED = 1
        private const val PAUSE = 2
        private const val RESUME = 3
        private const val REQUEST_STOP = 4
        private const val DRAIN = 5
        private const val RELEASE = 6
        private const val STOP_ORPHAN = 7

        init {
            System.loadLibrary("ludashix11")
        }

        @JvmStatic
        fun open(containerId: Int): GameSession? {
            val token = nativeOpen(containerId)
            if (token == 0L) return null
            return GameSession(token)
        }

        @JvmStatic
        fun stopOrphanedGuest(): Boolean = nativeCommand(0, STOP_ORPHAN, Thread.currentThread())

        @JvmStatic
        private external fun nativeOpen(containerId: Int): Long

        @JvmStatic
        private external fun nativeCommand(token: Long, command: Int, caller: Thread? = null): Boolean
    }
}
