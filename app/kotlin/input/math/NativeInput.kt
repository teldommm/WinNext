package com.winlite.input.math

/** Reusable caller-owned buffers. Both axes of a source always cross JNI together. */
object NativeInput {
    init {
        System.loadLibrary("winlite_x11")
    }
    // Four axes followed by four device flat values and two triggers.
    @JvmStatic
    external fun physical(axes: FloatArray, dead: Float)
    @JvmStatic
    external fun openTouch(): Long
    @JvmStatic
    external fun closeTouch(id: Long)
    // A null layout reuses the geometry already cached by the router.
    @JvmStatic
    external fun routeTouch(
        id: Long,
        action: Int,
        layout: FloatArray?,
        elements: Int,
        points: FloatArray,
        count: Int,
        output: IntArray,
        width: Int,
        height: Int,
    ): Boolean
    @JvmStatic
    external fun openMouse(): Long
    @JvmStatic
    external fun closeMouse(handle: Long)
    @JvmStatic
    external fun mouseSource(
        handle: Long,
        index: Int,
        x: Float,
        y: Float,
        keys: Long,
        rx: Float,
        ry: Float,
        hx: Float,
        hy: Float,
        dead: Float,
        curve: Float,
    ): Boolean
    @JvmStatic
    external fun mouseFrame(handle: Long, nanos: Long, speed: Float): Long
    // Output vector, snapped key axes and visual axes. Returns the up/right/down/left bit mask.
    @JvmStatic
    external fun stick(
        out: FloatArray,
        x: Float,
        y: Float,
        radius: Float,
        dead: Float,
        sensitivity: Float,
        cross: Float,
        curve: Float,
        gamepad: Boolean,
    ): Int
    @JvmStatic
    external fun dpad(out: FloatArray, x: Float, y: Float, radius: Float, threshold: Float, held: Int): Int
    @JvmStatic
    external fun directions(x: Float, y: Float, threshold: Float, held: Int): Int
    // Velocity followed by the response vector.
    @JvmStatic
    external fun trackpad(
        state: FloatArray,
        x: Float,
        y: Float,
        dt: Float,
        density: Float,
        fullSpeed: Float,
        decay: Boolean,
    )
    @JvmStatic
    external fun motion(
        state: FloatArray,
        dx: Float,
        dy: Float,
        rawX: Float,
        rawY: Float,
        dt: Float,
        density: Float,
    ): Long
    @JvmStatic
    external fun anchor(
        centre: FloatArray,
        x: Float,
        y: Float,
        homeX: Float,
        homeY: Float,
        radius: Float,
        zone: Float,
        width: Int,
        height: Int,
        speed: Float,
        dtMs: Float,
        spawn: Boolean,
    ): Boolean
    // A zero initial distance requests the current span.
    @JvmStatic
    external fun pinch(dx: Float, dy: Float, distance: Float, scale: Float, min: Float, max: Float): Float
    @JvmStatic
    external fun tap(dx: Float, dy: Float, density: Float, slop: Float, elapsed: Long, timeout: Long): Boolean
    @JvmStatic
    external fun tapAction(count: Int, firstTap: Boolean, allTap: Boolean, enabled: Boolean): Int
    const val PAD = 0
    const val WHEEL = 1
    const val DRAG = 2
    const val PRESS = 1
    const val SCROLL_UP = 2
    const val SCROLL_DOWN = 3
    const val RIGHT_TAP = 4
    const val RELEASE = 5
    const val MOVE_BASE = 32
    @JvmStatic
    external fun screenGesture(
        state: LongArray,
        action: Int,
        id: Int,
        time: Long,
        positions: FloatArray,
        present: Int,
        density: Float,
    ): Int
    @JvmStatic
    external fun scroll(
        state: FloatArray,
        source: Int,
        delta: Float,
        dx: Float,
        dy: Float,
        extent: Float,
        density: Float,
    ): Int
    @JvmStatic
    external fun rangeScroll(offset: Float, delta: Float, span: Float, slop: Float): Float
    @JvmStatic
    external fun rangeIndex(position: Float, size: Float, count: Int): Int
}
