package com.winlator.cmod.core

/** Process-wide immutable instructions. Only the native token identifies a running session. */
internal object SessionBridge {
    init { System.loadLibrary("winlite_core") }

    private val plans = nativePlans()
    fun prepare(directAudio: Boolean): IntArray = plans[if (directAudio) 1 else 0].copyOf()
    fun rollback(): IntArray = plans[2].copyOf()
    fun shutdown(): IntArray = plans[3].copyOf()

    fun componentOrder(kinds: IntArray): IntArray = nativeStartOrder(kinds)

    fun open(containerId: Int): Long = nativeOpen(containerId)
    fun start(token: Long) = nativeCommand(token, 0)
    fun started(token: Long) = nativeCommand(token, 1)
    fun pause(token: Long, paused: Boolean) = nativeCommand(token, if (paused) 2 else 3)
    fun requestStop(token: Long) = nativeCommand(token, 4)
    fun drain(token: Long) = nativeCommand(token, 5, Thread.currentThread())
    fun release(token: Long) = nativeCommand(token, 6)
    fun stopOrphan() = nativeCommand(0, 7, Thread.currentThread())

    @JvmStatic private external fun nativeStartOrder(kinds: IntArray): IntArray
    @JvmStatic private external fun nativePlans(): Array<IntArray>
    @JvmStatic private external fun nativeOpen(containerId: Int): Long
    @JvmStatic private external fun nativeCommand(token: Long, command: Int, caller: Thread? = null): Boolean
}
