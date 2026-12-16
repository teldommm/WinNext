package com.winlator.cmod.core

internal object GuestProcesses {
    init {
        System.loadLibrary("winlite_core")
    }

    @JvmStatic external fun daemon(pid: Int, executable: ByteArray, stop: Boolean): Boolean
    @JvmStatic external fun killLauncher(pid: Int)
    @JvmStatic external fun pids(): IntArray
    @JvmStatic external fun running(): Boolean

    @JvmStatic external fun acquireContainerEdit(containerId: Int): Boolean
    @JvmStatic external fun releaseContainerEdit(containerId: Int)
}
