package com.winlite.input.gamepad

import com.winlite.input.controls.Binding
import kotlin.math.abs

internal fun updateGamepadBinding(state: GamepadState, binding: Binding, pressed: Boolean, offset: Float): Boolean {
    val buttonIndex = binding.ordinal - Binding.GAMEPAD_BUTTON_A.ordinal
    val trigger = if (!pressed) 0f else if (offset == 0f) 1f else offset
    val magnitude = if (!pressed) 0f else if (offset == 0f) 1f else abs(offset)
    val changed: Boolean
    when (binding) {
        Binding.GAMEPAD_BUTTON_L2 -> {
            changed = java.lang.Float.compare(state.triggerL, trigger) != 0
            state.triggerL = trigger
        }
        Binding.GAMEPAD_BUTTON_R2 -> {
            changed = java.lang.Float.compare(state.triggerR, trigger) != 0
            state.triggerR = trigger
        }
        Binding.GAMEPAD_LEFT_THUMB_UP, Binding.GAMEPAD_LEFT_THUMB_DOWN -> {
            val value = if (pressed && binding == Binding.GAMEPAD_LEFT_THUMB_UP) -magnitude else magnitude
            changed = java.lang.Float.compare(state.thumbLY, value) != 0
            state.thumbLY = value
        }
        Binding.GAMEPAD_LEFT_THUMB_LEFT, Binding.GAMEPAD_LEFT_THUMB_RIGHT -> {
            val value = if (pressed && binding == Binding.GAMEPAD_LEFT_THUMB_LEFT) -magnitude else magnitude
            changed = java.lang.Float.compare(state.thumbLX, value) != 0
            state.thumbLX = value
        }
        Binding.GAMEPAD_RIGHT_THUMB_UP, Binding.GAMEPAD_RIGHT_THUMB_DOWN -> {
            val value = if (pressed && binding == Binding.GAMEPAD_RIGHT_THUMB_UP) -magnitude else magnitude
            changed = java.lang.Float.compare(state.thumbRY, value) != 0
            state.thumbRY = value
        }
        Binding.GAMEPAD_RIGHT_THUMB_LEFT, Binding.GAMEPAD_RIGHT_THUMB_RIGHT -> {
            val value = if (pressed && binding == Binding.GAMEPAD_RIGHT_THUMB_LEFT) -magnitude else magnitude
            changed = java.lang.Float.compare(state.thumbRX, value) != 0
            state.thumbRX = value
        }
        Binding.GAMEPAD_DPAD_UP, Binding.GAMEPAD_DPAD_RIGHT,
        Binding.GAMEPAD_DPAD_DOWN, Binding.GAMEPAD_DPAD_LEFT -> {
            val index = binding.ordinal - Binding.GAMEPAD_DPAD_UP.ordinal
            changed = state.dpad[index] != pressed
            state.dpad[index] = pressed
        }
        else -> {
            if (buttonIndex > ExternalController.IDX_BUTTON_R2) return false
            changed = state.isPressed(buttonIndex) != pressed
            if (changed) state.setPressed(buttonIndex, pressed)
        }
    }
    return changed
}
