package com.winlator.cmod.math

/** Screen coordinates determine gain. Cursor coordinates carry the user's speed setting. */
class PointerAccel : MotionAccumulator() {
    private var lastTimeMs = -1L

    fun begin(timeMs: Long) {
        reset()
        lastTimeMs = timeMs
    }

    fun add(dx: Float, dy: Float, rawX: Float, rawY: Float, timeMs: Long, density: Float) {
        val dt = if (lastTimeMs < 0) 1f / 60f else (timeMs - lastTimeMs) / 1000f
        lastTimeMs = timeMs
        move(dx, dy, rawX, rawY, dt, if (density > 0f) density else 1f)
    }
}
