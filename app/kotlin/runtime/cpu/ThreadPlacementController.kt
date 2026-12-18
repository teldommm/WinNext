package com.winlite.runtime.cpu

import com.winlite.platform.ApplicationTasks

/** Serializes lifecycle commands and transfers ownership once on release. */
class ThreadPlacementController private constructor(private var handle: Long) {
    companion object {
        private val releaseTasks = ApplicationTasks(1)

        @JvmStatic
        fun create(): ThreadPlacementController? {
            if (!ThreadAffinity.load()) return null
            val handle = ThreadAffinity.create(Runtime.getRuntime().availableProcessors())
            return if (handle == 0L) null else ThreadPlacementController(handle)
        }
    }

    @Synchronized
    fun start() {
        if (handle != 0L) ThreadAffinity.placement(handle, true)
    }

    @Synchronized
    fun stop() {
        if (handle != 0L) ThreadAffinity.placement(handle, false)
    }

    @Synchronized
    fun setHints(display: Long, limited: Boolean) {
        if (handle != 0L) ThreadAffinity.hints(handle, display, limited)
    }

    @Synchronized
    fun setPowerLimited(limited: Boolean) {
        if (handle != 0L) ThreadAffinity.power(handle, limited)
    }

    @Synchronized
    fun release() {
        val owned = handle
        if (owned == 0L) return
        handle = 0L
        ThreadAffinity.stop(owned)
        // Joining can wait for procfs or X11.
        releaseTasks.launch { ThreadAffinity.destroy(owned) }
    }
}
