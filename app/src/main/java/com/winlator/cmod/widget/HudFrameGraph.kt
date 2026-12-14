package com.winlator.cmod.widget

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.ln

/** Rolling native FPS samples painted on the same clock as the HUD. */
internal class HudFrameGraph(density: Float, private val height: Float) {
    private val fps = IntArray(CAPACITY)
    private val times = LongArray(CAPACITY)
    private val path = Path()
    private val trace = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GREEN
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val baseline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(128, 0x60, 0x60, 0x60)
        strokeWidth = density
    }
    private var next = 0
    private var count = 0
    private var offsetNs = 0L
    private var pausedAtNs = 0L
    private var pathWidth = 0f

    fun setOpacity(detailOpacity: Float) {
        baseline.alpha = Math.round(128 * detailOpacity)
    }

    fun pause(nowNs: Long) {
        if (count > 0 && pausedAtNs == 0L) pausedAtNs = nowNs
    }

    fun record(sample: HudFrameMeter.Sample, nowNs: Long) {
        if (count == 0 && !sample.hasFrames) return
        if (pausedAtNs != 0L) {
            offsetNs += nowNs - pausedAtNs
            pausedAtNs = 0L
        }
        var timeNs = nowNs - offsetNs
        if (count > 0) {
            val previous = (next + CAPACITY - 1) % CAPACITY
            val previousFps = fps[previous]
            if (sample.fps == 0 && previousFps == 0) return
            if (sample.fps == 0 || previousFps == 0) {
                val stall = (timeNs - times[previous] - SCROLL_DELAY_NS).coerceAtLeast(0)
                offsetNs += stall
                timeNs -= stall
            }
        }
        fps[next] = sample.fps
        times[next] = timeNs
        next = (next + 1) % CAPACITY
        count = (count + 1).coerceAtMost(CAPACITY)
        pathWidth = 0f
    }

    fun clear() {
        next = 0
        count = 0
        offsetNs = 0
        pausedAtNs = 0
        pathWidth = 0f
    }

    /** Returns true while the trace still has samples to reveal. */
    fun draw(canvas: Canvas, left: Float, centerY: Float, width: Float, nowNs: Long): Boolean {
        if (width <= 0f || count == 0) return false
        val bottom = centerY + height * 0.5f
        val right = left + width
        canvas.drawLine(left, bottom, right, bottom, baseline)
        if (count < 2) return false

        val newest = times[(next + CAPACITY - 1) % CAPACITY]
        val clock = if (pausedAtNs != 0L) pausedAtNs else nowNs
        val visibleEnd = minOf(clock - offsetNs - SCROLL_DELAY_NS, newest)
        val pixelsPerNs = width / HISTORY_NS
        if (pathWidth != width) rebuild(width, pixelsPerNs, newest)

        val stroke = trace.strokeWidth
        val save = canvas.save()
        try {
            canvas.clipRect(left, bottom - height - stroke, right, bottom + stroke)
            canvas.translate(right + (newest - visibleEnd) * pixelsPerNs, bottom)
            canvas.drawPath(path, trace)
        } finally {
            canvas.restoreToCount(save)
        }
        return pausedAtNs == 0L && visibleEnd < newest
    }

    private fun rebuild(width: Float, pixelsPerNs: Float, newest: Long) {
        val first = (next - count + CAPACITY) % CAPACITY
        var previousTime = times[first]
        var x = (previousTime - newest) * pixelsPerNs
        var y = -height * fraction(fps[first])
        path.rewind()
        path.moveTo(x, y)
        for (i in 1 until count) {
            val index = (first + i) % CAPACITY
            val time = times[index]
            val nextX = (time - newest) * pixelsPerNs
            val nextY = -height * fraction(fps[index])
            if (time - previousTime >= GAP_NS) {
                path.moveTo(nextX, nextY)
            } else {
                // Horizontal tangents preserve the observed extremes.
                val third = (nextX - x) / 3f
                path.cubicTo(x + third, y, nextX - third, nextY, nextX, nextY)
            }
            previousTime = time
            x = nextX
            y = nextY
        }
        pathWidth = width
    }

    private fun fraction(sample: Int): Float =
        (ln(sample.coerceIn(MIN_FPS, MAX_FPS).toDouble() / MIN_FPS) / LOG_SPAN).toFloat()

    private companion object {
        const val HISTORY_NS = 15_600_000_000L
        const val SCROLL_DELAY_NS = 450_000_000L
        const val GAP_NS = 1_000_000_000L
        val CAPACITY = ((HISTORY_NS + SCROLL_DELAY_NS) / HudFrameMeter.INTERVAL_NS).toInt() + 3
        const val MIN_FPS = 30
        const val MAX_FPS = 120
        val LOG_SPAN = ln(MAX_FPS.toDouble() / MIN_FPS)
    }
}
