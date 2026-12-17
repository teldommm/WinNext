package com.winlator.cmod.inputcontrols

import kotlin.math.abs

/** Android-side state shared by input remapping and the native gamepad writer. */
class GamepadState {
    @JvmField var thumbLX = 0f
    @JvmField var thumbLY = 0f
    @JvmField var thumbRX = 0f
    @JvmField var thumbRY = 0f
    @JvmField var triggerL = 0f
    @JvmField var triggerR = 0f
    @JvmField val dpad = BooleanArray(4)
    @JvmField var buttons: Short = 0

    val isNeutral: Boolean
        get() = buttons.toInt() == 0 && dpad.none { it } &&
            abs(thumbLX) < IDLE_THRESHOLD && abs(thumbLY) < IDLE_THRESHOLD &&
            abs(thumbRX) < IDLE_THRESHOLD && abs(thumbRY) < IDLE_THRESHOLD &&
            triggerL < IDLE_THRESHOLD && triggerR < IDLE_THRESHOLD

    fun setPressed(buttonIndex: Int, pressed: Boolean) {
        val flag = 1 shl buttonIndex
        val previous = buttons.toInt()
        buttons = (if (pressed) previous or flag else previous and flag.inv()).toShort()
    }

    fun isPressed(buttonIndex: Int): Boolean = (buttons.toInt() and (1 shl buttonIndex)) != 0

    fun getDPadX(): Byte = when {
        dpad[1] -> 1
        dpad[3] -> -1
        else -> 0
    }

    fun getDPadY(): Byte = when {
        dpad[0] -> -1
        dpad[2] -> 1
        else -> 0
    }

    fun copy(other: GamepadState) {
        thumbLX = other.thumbLX
        thumbLY = other.thumbLY
        thumbRX = other.thumbRX
        thumbRY = other.thumbRY
        triggerL = other.triggerL
        triggerR = other.triggerR
        buttons = other.buttons
        other.dpad.copyInto(dpad)
    }

    private companion object {
        const val IDLE_THRESHOLD = 0.05f
    }
}
