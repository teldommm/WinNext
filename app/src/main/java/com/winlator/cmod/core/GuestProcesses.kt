package com.winlator.cmod.core

internal object GuestProcesses {
    init {
        System.loadLibrary("ludashix11")
    }

    const val PAUSE = 0
    const val RESUME = 1
    const val TERMINATE = 2
    const val KILL = 3

    const val CACHE_SAVED = 1
    const val CACHE_TIMEOUT = 2
    const val CACHE_FAILED = 3

    @JvmStatic external fun session(): Long
    @JvmStatic external fun savePipelineCache(session: Long, caller: Thread): Int
    @JvmStatic external fun shutdown(session: Long)
    @JvmStatic external fun daemon(pid: Int, executable: ByteArray, stop: Boolean): Boolean
    @JvmStatic external fun controlSession(action: Int, launcher: Int, session: Long): Int

    @JvmStatic
    fun control(action: Int, launcher: Int): Int = controlSession(action, launcher, 0)

    @JvmStatic external fun pids(): IntArray
    @JvmStatic external fun running(): Boolean

    @JvmStatic external fun acquireContainerSession(containerId: Int): Boolean
    @JvmStatic external fun releaseContainerSession(containerId: Int)
    @JvmStatic external fun acquireContainerEdit(containerId: Int): Boolean
    @JvmStatic external fun releaseContainerEdit(containerId: Int)
}
