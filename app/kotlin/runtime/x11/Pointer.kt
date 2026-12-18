package com.winlite.runtime.x11

/** Pointer position and button state exposed by the X11 server. */
class Pointer internal constructor(private val xServer: XServer) {
    enum class Button {
        BUTTON_LEFT,
        BUTTON_MIDDLE,
        BUTTON_RIGHT,
        BUTTON_SCROLL_UP,
        BUTTON_SCROLL_DOWN,
        BUTTON_SCROLL_CLICK_LEFT,
        BUTTON_SCROLL_CLICK_RIGHT;

        /** The protocol numbers buttons from 1. */
        fun code(): Byte = (ordinal + 1).toByte()

        companion object {
            @JvmStatic
            fun fromCode(code: Int): Button? =
                if (code in 1..entries.size) entries[code - 1] else null
        }
    }

    val x: Short get() = xServer.nativeView()?.pointerState(0)?.toShort() ?: 0
    val y: Short get() = xServer.nativeView()?.pointerState(1)?.toShort() ?: 0

    /** Changes the starting position of the next event without notifying clients. */
    fun setX(x: Int) {
        setPositionSilently(x, y.toInt())
    }

    fun setY(y: Int) {
        setPositionSilently(x.toInt(), y)
    }

    fun setPositionSilently(x: Int, y: Int) {
        xServer.nativeView()?.positionPointerSilently(x, y)
    }

    fun isButtonPressed(button: Button): Boolean = xServer.isPointerButtonPressed(button)

    companion object {
        const val MAX_BUTTONS: Byte = 7
    }
}
