package com.winlator.cmod.xserver

import com.winlator.cmod.widget.NativeX11View
import com.winlator.cmod.widget.XServerRendererView
import com.winlator.cmod.winhandler.MouseEventFlags
import com.winlator.cmod.winhandler.WinHandler

/** Android input and window queries for the native Ludashi X11 server. */
class XServer(@JvmField val screenInfo: ScreenInfo, surfaceFormat: SurfaceFormat?) {
    @JvmField val pointer = Pointer(this)
    @JvmField val keyboard = Keyboard(this)

    val surfaceFormat = surfaceFormat ?: SurfaceFormat.DEFAULT

    @Volatile
    var xServerView: XServerRendererView? = null
        set(view) {
            field = view
            (view as? NativeX11View)?.setLocalInputEnabled(isLocalInputEnabled)
        }

    @Volatile
    var winHandler: WinHandler? = null
        set(handler) {
            field = handler
            handler?.setMouseDisabled(isMouseDisabled)
        }

    @Volatile
    var isRelativeMouseMovement = false
        @Synchronized set(relative) {
            if (field != relative) releasePointerButtons()
            field = relative
            nativeView()?.setRawInputEnabled(!relative)
        }

    @Volatile
    var isMouseDisabled = false
        @Synchronized set(disabled) {
            if (disabled && !field) {
                // Release held buttons before blocking input.
                releasePointerButtons()
                val handler = winHandler
                if (handler != null && isRelativeMouseMovement) {
                    handler.mouseEvent(MouseEventFlags.LEFTUP, 0f, 0f, 0)
                    handler.mouseEvent(MouseEventFlags.RIGHTUP, 0f, 0f, 0)
                    handler.mouseEvent(MouseEventFlags.MIDDLEUP, 0f, 0f, 0)
                }
            }
            field = disabled
            winHandler?.setMouseDisabled(disabled)
        }

    @Volatile
    var isLocalInputEnabled = true
        set(enabled) {
            field = enabled
            if (!enabled) {
                keyboard.clearSyntheticShift()
                shiftDown = 0
                relativeButtons = 0
            }
            nativeView()?.setLocalInputEnabled(enabled)
        }

    @Volatile private var relativeButtons = 0
    @Volatile private var shiftDown = 0

    internal fun nativeView(): NativeX11View? = xServerView as? NativeX11View

    /** Continuous movement of an absolute input source, also reported as raw XI2 motion. */
    fun injectPointerMove(x: Int, y: Int) {
        if (!isMouseDisabled) nativeView()?.moveAbsolute(x, y)
    }

    /** Moves an absolute input source without reporting raw XI2 motion. */
    fun injectPointerWarp(x: Int, y: Int) {
        if (!isMouseDisabled) nativeView()?.warpPointer(x, y)
    }

    fun injectPointerMoveDelta(dx: Int, dy: Int) {
        if (!isMouseDisabled) nativeView()?.moveRelative(dx, dy)
    }

    fun injectPointerButtonPress(button: Pointer.Button) = injectPointerButton(button, true)

    fun injectPointerButtonRelease(button: Pointer.Button) = injectPointerButton(button, false)

    internal fun isPointerButtonPressed(button: Pointer.Button): Boolean {
        val mask = 1 shl button.code().toInt()
        val buttons = if (isRelativeMouseMovement) relativeButtons else nativeView()?.pointerState(2) ?: 0
        return buttons and mask != 0
    }

    fun releasePointerButtons() {
        for (button in Pointer.Button.entries) {
            if (isPointerButtonPressed(button)) injectPointerButtonRelease(button)
        }
    }

    @Synchronized
    private fun injectPointerButton(button: Pointer.Button, down: Boolean) {
        if (isMouseDisabled || !isLocalInputEnabled) return
        if (!isRelativeMouseMovement) {
            nativeView()?.button(button, down)
            return
        }

        val mask = 1 shl button.code().toInt()
        if ((relativeButtons and mask != 0) == down) return
        relativeButtons = if (down) relativeButtons or mask else relativeButtons and mask.inv()
        val flags = MouseEventFlags.getFlagFor(button, down)
        if (flags == 0 || (flags == MouseEventFlags.WHEEL && !down)) return

        val wheel = when {
            flags != MouseEventFlags.WHEEL -> 0
            button == Pointer.Button.BUTTON_SCROLL_UP -> WHEEL_DELTA
            else -> -WHEEL_DELTA
        }
        winHandler?.mouseEvent(flags, 0f, 0f, wheel)
    }

    @JvmOverloads
    fun injectKeyPress(xKeycode: XKeycode, keysym: Int = 0) {
        if (!isLocalInputEnabled) return
        trackShift(xKeycode, true)
        nativeView()?.key(xKeycode.id.toInt() and 0xff, keysym, true)
    }

    fun injectKeyRelease(xKeycode: XKeycode) {
        trackShift(xKeycode, false)
        nativeView()?.key(xKeycode.id.toInt() and 0xff, 0, false)
    }

    private fun trackShift(key: XKeycode, down: Boolean) {
        val bit = when (key) {
            XKeycode.KEY_SHIFT_L -> 1
            XKeycode.KEY_SHIFT_R -> 2
            else -> return
        }
        shiftDown = if (down) shiftDown or bit else shiftDown and bit.inv()
    }

    internal fun isShiftHeld(): Boolean = shiftDown != 0

    private companion object {
        const val WHEEL_DELTA = 120
    }
}
