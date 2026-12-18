package com.winlite.runtime.x11

import com.winlite.runtime.guest.EnvironmentComponent
import com.winlite.runtime.guest.UnixSocketConfig

/** One native SysV namespace for the lifetime of the guest environment. */
class SysVSharedMemoryComponent(@JvmField val socketConfig: UnixSocketConfig) : EnvironmentComponent() {
    private var server = 0L

    @Synchronized
    override fun start() {
        if (server == 0L) server = nativeStart(socketConfig.path)
    }

    @Synchronized
    override fun stop() {
        if (server == 0L) return
        nativeStop(server)
        server = 0L
    }

    companion object {
        init {
            System.loadLibrary("winlite_x11")
        }

        @JvmStatic private external fun nativeStart(path: String): Long
        @JvmStatic private external fun nativeStop(server: Long)
    }
}
