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
        if (!SessionBridge.start(token)) return false
        launch.run()
        return SessionBridge.started(token)
    }

    fun setPaused(paused: Boolean) {
        SessionBridge.pause(token, paused)
    }

    fun requestStop(): Boolean = SessionBridge.requestStop(token)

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
            var failure: Throwable? = null
            var drained = false
            var stopped = false
            for (step in SessionBridge.shutdown()) {
                try {
                    when (step) {
                        ShutdownStep.BeforeDrain -> beforeDrain()
                        ShutdownStep.Drain -> drained = SessionBridge.drain(token)
                        ShutdownStep.StopComponents -> {
                            stopComponents.run()
                            stopped = true
                        }
                        ShutdownStep.SaveIfStopped -> if (drained && stopped) save.run()
                        ShutdownStep.Release -> check(SessionBridge.release(token)) { "Session release failed" }
                        ShutdownStep.Complete -> complete.run()
                    }
                } catch (error: Throwable) {
                    val previous = failure
                    if (previous == null) failure = error
                    else if (previous !== error) previous.addSuppressed(error)
                }
            }
            failure?.let { throw it }
        }
        work.close()
    }

    companion object {
        @JvmStatic
        fun open(containerId: Int): GameSession? {
            val token = SessionBridge.open(containerId)
            if (token == 0L) return null
            return GameSession(token)
        }

        @JvmStatic
        fun stopOrphanedGuest(): Boolean = SessionBridge.stopOrphan()
    }
}
