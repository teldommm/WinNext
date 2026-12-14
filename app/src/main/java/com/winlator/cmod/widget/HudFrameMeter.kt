package com.winlator.cmod.widget

/** Uses the native source and generated frame deltas for the selected game window. */
internal class HudFrameMeter {
    data class Sample(val fps: Int, val sourceFrameTimeMs: Double, val hasFrames: Boolean)

    private var startedAt = 0L
    private var sourceFrames = 0L
    private var generatedFrames = 0L

    fun start(nowNs: Long) {
        startedAt = nowNs
        sourceFrames = 0
        generatedFrames = 0
    }

    fun reset() = start(0)

    fun record(source: Long, generated: Long, nowNs: Long) {
        if (startedAt == 0L) {
            start(nowNs)
            return
        }
        sourceFrames += source
        generatedFrames += generated
    }

    fun sample(nowNs: Long): Sample? {
        if (startedAt == 0L) return null
        val elapsed = nowNs - startedAt
        if (elapsed < INTERVAL_NS) return null
        val frames = sourceFrames + generatedFrames
        val fps = Math.round(frames * 1_000_000_000f / elapsed)
        val frameTime = if (sourceFrames > 0) elapsed / (sourceFrames * 1_000_000.0) else 0.0
        start(nowNs)
        return Sample(fps, frameTime, frames > 0)
    }

    companion object {
        const val INTERVAL_NS = 350_000_000L
    }
}
