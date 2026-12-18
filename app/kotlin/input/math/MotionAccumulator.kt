package com.winlite.input.math

/** One instance per source, confined to its input thread. */
open class MotionAccumulator {
    private val state = FloatArray(3) // Fractional X/Y and smoothed speed.
    private var pixels = 0L

    /** One foreground session. No input coordinates are retained. */
    class Profile {
        private val samples = LongArray(4096)
        private var calls = 0L

        fun start() {
            active = this
        }

        @Synchronized
        internal fun record(ns: Long) {
            if (active === this) samples[(calls++ % samples.size).toInt()] = ns
        }

        @Synchronized
        fun finish(): String {
            if (active === this) active = null
            val count = minOf(calls, samples.size.toLong()).toInt()
            val times = samples.copyOf(count)
            times.sort()

            return buildString {
                append("MotionJNI calls=").append(calls).append(" recent=").append(count)
                if (count > 0) {
                    for (percentile in intArrayOf(50, 95, 99)) {
                        append(" p").append(percentile).append("_ns=")
                        append(times[(count * percentile - 1) / 100])
                    }
                }
                calls = 0
            }
        }
    }

    fun add(dx: Float, dy: Float) {
        move(dx, dy, 0f, 0f, 0f, 0f)
    }

    protected fun move(dx: Float, dy: Float, rawX: Float, rawY: Float, dt: Float, density: Float) {
        val profile = active
        val start = if (profile == null) 0L else System.nanoTime()
        pixels = NativeInput.motion(state, dx, dy, rawX, rawY, dt, density)
        profile?.record(System.nanoTime() - start)
    }

    fun x(): Int = (pixels shr 32).toInt()
    fun y(): Int = pixels.toInt()

    fun reset() {
        state.fill(0f)
        pixels = 0L
    }

    private companion object {
        @Volatile
        var active: Profile? = null
    }
}
