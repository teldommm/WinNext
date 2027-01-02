package input

import kotlin.math.abs
import kotlin.math.hypot

/** Stabilize exactly one pair of nearby taps, never a chain of adjacent targets. */
internal class TouchscreenTapAnchor(private val density: Float) {
    private var pending = false
    private var time = 0L
    private var rawX = 0f
    private var rawY = 0f
    private var guestX = 0
    private var guestY = 0

    fun reset() { pending = false }

    fun update(x: Float, y: Float, now: Long) {
        if (pending && (now < time || now - time >= 200L ||
                hypot(x - rawX, y - rawY) >= 8f * density)) reset()
    }

    fun resolve(
        x: Float, y: Float, mappedX: Int, mappedY: Int, now: Long, enabled: Boolean,
        map: (Float, Float) -> FloatArray?,
    ): Pair<Int, Int> {
        if (!enabled) {
            reset()
            return mappedX to mappedY
        }
        if (pending && now >= time && now - time < 500L &&
            hypot(x - rawX, y - rawY) < 36f * density) {
            // Validate that the previous touch still points to the same guest
            // location; a changed zoom, pan, resolution or keyboard can move it.
            val previous = map(rawX, rawY)
            if (previous != null && abs(previous[0] - guestX) < 2f && abs(previous[1] - guestY) < 2f) {
                reset()
                return guestX to guestY
            }
        }
        pending = true
        time = now
        rawX = x
        rawY = y
        guestX = mappedX
        guestY = mappedY
        return mappedX to mappedY
    }
}
