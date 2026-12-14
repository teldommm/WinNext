package com.winlator.cmod.widget

/** Recent X11 frame intervals for the Modern HUD's ms readout. */
internal class FrameTimeHistory {
    private val frameIntervalsNs = IntArray(FRAME_HISTORY_CAPACITY)
    private var intervalIndex = 0
    private var intervalCount = 0
    private var lastNs = 0L

    @Synchronized
    fun add(timeNs: Long) {
        val elapsedNs = timeNs - lastNs
        if (lastNs == 0L || elapsedNs < 0 || elapsedNs >= STALL_NS) {
            reset()
        } else if (elapsedNs > 0) {
            frameIntervalsNs[intervalIndex] = elapsedNs.toInt()
            intervalIndex = (intervalIndex + 1) % FRAME_HISTORY_CAPACITY
            intervalCount = minOf(intervalCount + 1, FRAME_HISTORY_CAPACITY)
        }
        lastNs = timeNs
    }

    @Synchronized
    fun averageFrameTimeMs(nowNs: Long): Double {
        if (intervalCount == 0 || nowNs - lastNs >= STALL_NS) return 0.0

        var sumNs = 0L
        var count = 0
        var index = intervalIndex
        // Use the newest complete intervals covering roughly two seconds.
        while (count < intervalCount && sumNs < AVERAGE_WINDOW_NS) {
            if (index == 0) index = FRAME_HISTORY_CAPACITY
            sumNs += frameIntervalsNs[--index]
            count++
        }
        return sumNs / (count * 1_000_000.0)
    }

    @Synchronized
    fun reset() {
        lastNs = 0
        intervalIndex = 0
        intervalCount = 0
    }

    private companion object {
        const val STALL_NS = 1_000_000_000L
        const val AVERAGE_WINDOW_NS = 2_000_000_000L
        const val FRAME_HISTORY_CAPACITY = 5_000
    }
}
