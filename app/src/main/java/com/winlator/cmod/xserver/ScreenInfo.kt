package com.winlator.cmod.xserver

class ScreenInfo {
    @JvmField val width: Short
    @JvmField val height: Short

    constructor(value: String) {
        val parts = DIMENSION_SEPARATOR.split(value)
        width = parts[0].toShort()
        height = parts[1].toShort()
    }

    constructor(width: Int, height: Int) {
        this.width = width.toShort()
        this.height = height.toShort()
    }

    override fun toString(): String = "${width}x${height}"

    private companion object {
        val DIMENSION_SEPARATOR = java.util.regex.Pattern.compile("x")
    }
}
