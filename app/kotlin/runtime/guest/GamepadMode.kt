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
        val xinput = WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()
        val dinput = WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()
        return when (inputType and (xinput or dinput)) {
            xinput -> XINPUT
            dinput -> DINPUT
            0 -> NONE
            else -> BOTH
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
}
