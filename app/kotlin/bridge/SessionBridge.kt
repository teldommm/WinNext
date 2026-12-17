package com.winlator.cmod.core

/** Process-wide immutable instructions. Only the native token identifies a running session. */
internal object SessionBridge {
    init { System.loadLibrary("winlite_core") }

    private fun <T> decode(ids: IntArray, steps: List<T>, id: (T) -> Int): List<T> {
        val remaining = steps.associateByTo(mutableMapOf(), id)
        val result = ids.map { remaining.remove(it) ?: error("Unknown or repeated session step $it") }
        check(remaining.isEmpty()) { "Missing session steps ${remaining.values}" }
        return java.util.Collections.unmodifiableList(result)
    }

    // Validate every plan before opening a session, including cleanup after a partial launch.
    private val plans = nativePlans().also { check(it.size == 4) }
    private val standard = decode(plans[0], PreparationStep.entries - PreparationStep.DirectAudio, PreparationStep::id)
    private val direct = decode(plans[1], PreparationStep.entries, PreparationStep::id)
    private val cleanup = decode(plans[2], RollbackAction.entries, RollbackAction::id)
    private val shutdown = decode(plans[3], ShutdownStep.entries, ShutdownStep::id)

    fun prepare(directAudio: Boolean) = if (directAudio) direct else standard
    fun rollback() = cleanup
    fun shutdown() = shutdown

    fun componentOrder(kinds: IntArray): IntArray = nativeStartOrder(kinds)

    fun open(containerId: Int): Long = nativeOpen(containerId)
    fun start(token: Long) = nativeCommand(token, GameSessionCommand.Start.id)
    fun started(token: Long) = nativeCommand(token, GameSessionCommand.Started.id)
    fun pause(token: Long, paused: Boolean) = nativeCommand(token, if (paused) GameSessionCommand.Pause.id else GameSessionCommand.Resume.id)
    fun requestStop(token: Long) = nativeCommand(token, GameSessionCommand.RequestStop.id)
    fun drain(token: Long) = nativeCommand(token, GameSessionCommand.Drain.id, Thread.currentThread())
    fun release(token: Long) = nativeCommand(token, GameSessionCommand.Release.id)
    fun stopOrphan() = nativeCommand(0, GameSessionCommand.StopOrphan.id, Thread.currentThread())

    @JvmStatic private external fun nativeStartOrder(kinds: IntArray): IntArray
    @JvmStatic private external fun nativePlans(): Array<IntArray>
    @JvmStatic private external fun nativeOpen(containerId: Int): Long
    @JvmStatic private external fun nativeCommand(token: Long, command: Int, caller: Thread? = null): Boolean
}
