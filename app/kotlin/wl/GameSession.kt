package com.winlator.cmod.core

import java.util.concurrent.Executors

class GameSession private constructor(private val token: Long) {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "WinLiteSession") }

    @Synchronized
    fun prepare(task: Runnable) {
        if (!worker.isShutdown) worker.execute(task)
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

    @Synchronized
    fun finish(stopComponents: Runnable, save: Runnable, complete: Runnable) {
        if (worker.isShutdown) return
        worker.execute {
            try {
                val stopped = try {
                    nativeCommand(token, DRAIN, Thread.currentThread())
                } finally {
                    stopComponents.run()
                }
                if (stopped) save.run()
            } finally {
                nativeCommand(token, RELEASE)
                complete.run()
            }
        }
        worker.shutdown()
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
