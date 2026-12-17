package com.winlator.cmod.winhandler

import com.winlator.cmod.xserver.Pointer.Button

object MouseEventFlags {
    const val MOVE = 0x0001
    const val LEFTDOWN = 0x0002
    const val LEFTUP = 0x0004
    const val RIGHTDOWN = 0x0008
    const val RIGHTUP = 0x0010
    const val MIDDLEDOWN = 0x0020
    const val MIDDLEUP = 0x0040
    const val XDOWN = 0x0080
    const val XUP = 0x0100
    const val WHEEL = 0x0800
    const val VIRTUALDESK = 0x4000
    const val ABSOLUTE = 0x8000

    @JvmStatic
    fun getFlagFor(button: Button, isActionDown: Boolean): Int = when (button) {
        Button.BUTTON_LEFT -> if (isActionDown) LEFTDOWN else LEFTUP
        Button.BUTTON_MIDDLE -> if (isActionDown) MIDDLEDOWN else MIDDLEUP
        Button.BUTTON_RIGHT -> if (isActionDown) RIGHTDOWN else RIGHTUP
        Button.BUTTON_SCROLL_DOWN, Button.BUTTON_SCROLL_UP -> WHEEL
        else -> 0
    }
}
