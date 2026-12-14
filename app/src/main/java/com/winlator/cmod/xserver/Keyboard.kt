package com.winlator.cmod.xserver

import android.view.KeyCharacterMap
import android.view.KeyEvent
import com.winlator.cmod.inputcontrols.ExternalController

/** Translates Android key events. The Rust X server owns the pressed keys and modifiers. */
class Keyboard(private val xServer: XServer) {
    // Android keycode whose press added a synthetic Shift_L, or -1 (main thread only).
    private var syntheticShiftFor = -1

    fun onKeyEvent(event: KeyEvent): Boolean {
        if (ExternalController.isControllerKeyEvent(event)) return false
        val keyCode = event.keyCode
        if (keyCode !in keycodeMap.indices) return false
        val mapped = keycodeMap[keyCode]
        val action = event.action
        if (action == KeyEvent.ACTION_DOWN && event.repeatCount > 0) return mapped != null
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return true
        val xKeycode = mapped ?: return false

        if (keyCode == KeyEvent.KEYCODE_TAB || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (action == KeyEvent.ACTION_DOWN) xServer.injectKeyPress(xKeycode)
            else xServer.injectKeyRelease(xKeycode)
            return true
        }

        if (action == KeyEvent.ACTION_DOWN) {
            // Soft keyboards may report Shift as a meta state without a Shift key event.
            val needsShift = event.isShiftPressed || keyCode == KeyEvent.KEYCODE_AT ||
                keyCode == KeyEvent.KEYCODE_STAR || keyCode == KeyEvent.KEYCODE_POUND ||
                keyCode == KeyEvent.KEYCODE_PLUS
            if (needsShift && !xServer.isShiftHeld()) {
                xServer.injectKeyPress(XKeycode.KEY_SHIFT_L)
                syntheticShiftFor = keyCode
            }
            xServer.injectKeyPress(xKeycode, if (xKeycode == XKeycode.KEY_ENTER) 0 else keysymFor(event))
        } else {
            xServer.injectKeyRelease(xKeycode)
            if (syntheticShiftFor == keyCode) {
                clearSyntheticShift()
                xServer.injectKeyRelease(XKeycode.KEY_SHIFT_L)
            }
        }
        return true
    }

    internal fun clearSyntheticShift() {
        syntheticShiftFor = -1
    }

    /** Latin-1 letters can follow the keyboard layout without remapping Wine's symbol keys. */
    private fun keysymFor(event: KeyEvent): Int {
        val character = event.unicodeChar
        if (character and KeyCharacterMap.COMBINING_ACCENT != 0) return 0
        return if (character in 0x41..0xFF && Character.isLetter(character)) character else 0
    }

    private val keycodeMap = arrayOfNulls<XKeycode>(KeyEvent.getMaxKeyCode() + 1).apply {
        this[KeyEvent.KEYCODE_ESCAPE] = XKeycode.KEY_ESC
        this[KeyEvent.KEYCODE_ENTER] = XKeycode.KEY_ENTER
        this[KeyEvent.KEYCODE_DPAD_LEFT] = XKeycode.KEY_LEFT
        this[KeyEvent.KEYCODE_DPAD_RIGHT] = XKeycode.KEY_RIGHT
        this[KeyEvent.KEYCODE_DPAD_UP] = XKeycode.KEY_UP
        this[KeyEvent.KEYCODE_DPAD_DOWN] = XKeycode.KEY_DOWN
        this[KeyEvent.KEYCODE_DEL] = XKeycode.KEY_BKSP
        this[KeyEvent.KEYCODE_INSERT] = XKeycode.KEY_INSERT
        this[KeyEvent.KEYCODE_FORWARD_DEL] = XKeycode.KEY_DEL
        this[KeyEvent.KEYCODE_MOVE_HOME] = XKeycode.KEY_HOME
        this[KeyEvent.KEYCODE_MOVE_END] = XKeycode.KEY_END
        this[KeyEvent.KEYCODE_PAGE_UP] = XKeycode.KEY_PRIOR
        this[KeyEvent.KEYCODE_PAGE_DOWN] = XKeycode.KEY_NEXT
        this[KeyEvent.KEYCODE_SHIFT_LEFT] = XKeycode.KEY_SHIFT_L
        this[KeyEvent.KEYCODE_SHIFT_RIGHT] = XKeycode.KEY_SHIFT_R
        this[KeyEvent.KEYCODE_CTRL_LEFT] = XKeycode.KEY_CTRL_L
        this[KeyEvent.KEYCODE_CTRL_RIGHT] = XKeycode.KEY_CTRL_R
        this[KeyEvent.KEYCODE_ALT_LEFT] = XKeycode.KEY_ALT_L
        this[KeyEvent.KEYCODE_ALT_RIGHT] = XKeycode.KEY_ALT_R
        this[KeyEvent.KEYCODE_TAB] = XKeycode.KEY_TAB
        this[KeyEvent.KEYCODE_SPACE] = XKeycode.KEY_SPACE
        this[KeyEvent.KEYCODE_A] = XKeycode.KEY_A
        this[KeyEvent.KEYCODE_B] = XKeycode.KEY_B
        this[KeyEvent.KEYCODE_C] = XKeycode.KEY_C
        this[KeyEvent.KEYCODE_D] = XKeycode.KEY_D
        this[KeyEvent.KEYCODE_E] = XKeycode.KEY_E
        this[KeyEvent.KEYCODE_F] = XKeycode.KEY_F
        this[KeyEvent.KEYCODE_G] = XKeycode.KEY_G
        this[KeyEvent.KEYCODE_H] = XKeycode.KEY_H
        this[KeyEvent.KEYCODE_I] = XKeycode.KEY_I
        this[KeyEvent.KEYCODE_J] = XKeycode.KEY_J
        this[KeyEvent.KEYCODE_K] = XKeycode.KEY_K
        this[KeyEvent.KEYCODE_L] = XKeycode.KEY_L
        this[KeyEvent.KEYCODE_M] = XKeycode.KEY_M
        this[KeyEvent.KEYCODE_N] = XKeycode.KEY_N
        this[KeyEvent.KEYCODE_O] = XKeycode.KEY_O
        this[KeyEvent.KEYCODE_P] = XKeycode.KEY_P
        this[KeyEvent.KEYCODE_Q] = XKeycode.KEY_Q
        this[KeyEvent.KEYCODE_R] = XKeycode.KEY_R
        this[KeyEvent.KEYCODE_S] = XKeycode.KEY_S
        this[KeyEvent.KEYCODE_T] = XKeycode.KEY_T
        this[KeyEvent.KEYCODE_U] = XKeycode.KEY_U
        this[KeyEvent.KEYCODE_V] = XKeycode.KEY_V
        this[KeyEvent.KEYCODE_W] = XKeycode.KEY_W
        this[KeyEvent.KEYCODE_X] = XKeycode.KEY_X
        this[KeyEvent.KEYCODE_Y] = XKeycode.KEY_Y
        this[KeyEvent.KEYCODE_Z] = XKeycode.KEY_Z
        this[KeyEvent.KEYCODE_0] = XKeycode.KEY_0
        this[KeyEvent.KEYCODE_1] = XKeycode.KEY_1
        this[KeyEvent.KEYCODE_2] = XKeycode.KEY_2
        this[KeyEvent.KEYCODE_3] = XKeycode.KEY_3
        this[KeyEvent.KEYCODE_4] = XKeycode.KEY_4
        this[KeyEvent.KEYCODE_5] = XKeycode.KEY_5
        this[KeyEvent.KEYCODE_6] = XKeycode.KEY_6
        this[KeyEvent.KEYCODE_7] = XKeycode.KEY_7
        this[KeyEvent.KEYCODE_8] = XKeycode.KEY_8
        this[KeyEvent.KEYCODE_9] = XKeycode.KEY_9
        this[KeyEvent.KEYCODE_STAR] = XKeycode.KEY_8
        this[KeyEvent.KEYCODE_POUND] = XKeycode.KEY_3
        this[KeyEvent.KEYCODE_COMMA] = XKeycode.KEY_COMMA
        this[KeyEvent.KEYCODE_PERIOD] = XKeycode.KEY_PERIOD
        this[KeyEvent.KEYCODE_SEMICOLON] = XKeycode.KEY_SEMICOLON
        this[KeyEvent.KEYCODE_APOSTROPHE] = XKeycode.KEY_APOSTROPHE
        this[KeyEvent.KEYCODE_LEFT_BRACKET] = XKeycode.KEY_BRACKET_LEFT
        this[KeyEvent.KEYCODE_RIGHT_BRACKET] = XKeycode.KEY_BRACKET_RIGHT
        this[KeyEvent.KEYCODE_GRAVE] = XKeycode.KEY_GRAVE
        this[KeyEvent.KEYCODE_MINUS] = XKeycode.KEY_MINUS
        this[KeyEvent.KEYCODE_PLUS] = XKeycode.KEY_EQUAL
        this[KeyEvent.KEYCODE_EQUALS] = XKeycode.KEY_EQUAL
        this[KeyEvent.KEYCODE_SLASH] = XKeycode.KEY_SLASH
        this[KeyEvent.KEYCODE_AT] = XKeycode.KEY_2
        this[KeyEvent.KEYCODE_BACKSLASH] = XKeycode.KEY_BACKSLASH
        this[KeyEvent.KEYCODE_NUMPAD_DIVIDE] = XKeycode.KEY_KP_DIVIDE
        this[KeyEvent.KEYCODE_NUMPAD_MULTIPLY] = XKeycode.KEY_KP_MULTIPLY
        this[KeyEvent.KEYCODE_NUMPAD_SUBTRACT] = XKeycode.KEY_KP_SUBTRACT
        this[KeyEvent.KEYCODE_NUMPAD_ADD] = XKeycode.KEY_KP_ADD
        this[KeyEvent.KEYCODE_NUMPAD_DOT] = XKeycode.KEY_KP_DEL
        this[KeyEvent.KEYCODE_NUMPAD_0] = XKeycode.KEY_KP_0
        this[KeyEvent.KEYCODE_NUMPAD_1] = XKeycode.KEY_KP_1
        this[KeyEvent.KEYCODE_NUMPAD_2] = XKeycode.KEY_KP_2
        this[KeyEvent.KEYCODE_NUMPAD_3] = XKeycode.KEY_KP_3
        this[KeyEvent.KEYCODE_NUMPAD_4] = XKeycode.KEY_KP_4
        this[KeyEvent.KEYCODE_NUMPAD_5] = XKeycode.KEY_KP_5
        this[KeyEvent.KEYCODE_NUMPAD_6] = XKeycode.KEY_KP_6
        this[KeyEvent.KEYCODE_NUMPAD_7] = XKeycode.KEY_KP_7
        this[KeyEvent.KEYCODE_NUMPAD_8] = XKeycode.KEY_KP_8
        this[KeyEvent.KEYCODE_NUMPAD_9] = XKeycode.KEY_KP_9
        this[KeyEvent.KEYCODE_F1] = XKeycode.KEY_F1
        this[KeyEvent.KEYCODE_F2] = XKeycode.KEY_F2
        this[KeyEvent.KEYCODE_F3] = XKeycode.KEY_F3
        this[KeyEvent.KEYCODE_F4] = XKeycode.KEY_F4
        this[KeyEvent.KEYCODE_F5] = XKeycode.KEY_F5
        this[KeyEvent.KEYCODE_F6] = XKeycode.KEY_F6
        this[KeyEvent.KEYCODE_F7] = XKeycode.KEY_F7
        this[KeyEvent.KEYCODE_F8] = XKeycode.KEY_F8
        this[KeyEvent.KEYCODE_F9] = XKeycode.KEY_F9
        this[KeyEvent.KEYCODE_F10] = XKeycode.KEY_F10
        this[KeyEvent.KEYCODE_F11] = XKeycode.KEY_F11
        this[KeyEvent.KEYCODE_F12] = XKeycode.KEY_F12
        this[KeyEvent.KEYCODE_NUM_LOCK] = XKeycode.KEY_NUM_LOCK
        this[KeyEvent.KEYCODE_CAPS_LOCK] = XKeycode.KEY_CAPS_LOCK
    }
}
