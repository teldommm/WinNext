package com.winlator.cmod.winhandler

import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut

/** Which Windows gamepad APIs see the controllers for this launch. */
object GamepadMode {
    const val BOTH = 0
    const val XINPUT = 1
    const val DINPUT = 2
    const val NONE = 3

    init {
        System.loadLibrary("winlite_core")
    }

    @JvmStatic
    fun fromSettings(exclusive: Boolean, inputType: Int): Int = nativeFromSettings(exclusive, inputType)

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
    fun registryValue(mode: Int): String? = nativeRegistryValue(mode)

    @JvmStatic private external fun nativeFromSettings(exclusive: Boolean, inputType: Int): Int
    @JvmStatic private external fun nativeRegistryValue(mode: Int): String?
}
