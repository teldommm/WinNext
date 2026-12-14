package com.winlator.cmod.winhandler

import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut

/** Which Windows gamepad APIs see the controllers for this launch. */
object GamepadMode {
    const val BOTH = 0
    const val XINPUT = 1
    const val DINPUT = 2
    const val NONE = 3

    @JvmStatic
    fun fromSettings(exclusive: Boolean, inputType: Int): Int {
        if (!exclusive) return BOTH
        val xinput = inputType and WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt() != 0
        val dinput = inputType and WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt() != 0
        return when {
            xinput && dinput -> BOTH
            xinput -> XINPUT
            dinput -> DINPUT
            else -> NONE
        }
    }

    /** Shortcut settings override the container when the corresponding extra is present. */
    @JvmStatic
    fun resolve(container: Container, shortcut: Shortcut?): Int {
        val inputType = shortcut?.getExtra("inputType")?.toIntOrNull() ?: container.inputType
        val exclusive = shortcut?.getExtra("exclusiveXInput")
        return fromSettings(
            if (exclusive.isNullOrEmpty()) container.isExclusiveXInput else exclusive == "1",
            inputType,
        )
    }

    /**
     * Per-device value for the Wine DirectInput Joysticks registry key. Wine 11 builds with
     * d8b9b7c also hide disabled devices from XInput. NONE additionally skips fake evdev nodes.
     */
    @JvmStatic
    fun registryValue(mode: Int): String? = when (mode) {
        XINPUT, NONE -> "disabled"
        DINPUT -> "override"
        else -> null
    }
}
