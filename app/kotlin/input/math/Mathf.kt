package com.winlite.input.math

import kotlin.math.floor

object Mathf {
    @JvmStatic
    fun clamp(x: Float, min: Float, max: Float): Float = when {
        x < min -> min
        x > max -> max
        else -> x
    }

    @JvmStatic
    fun clamp(x: Int, min: Int, max: Int): Int = when {
        x < min -> min
        x > max -> max
        else -> x
    }

    @JvmStatic
    fun roundTo(x: Float, step: Float): Float = (floor((x / step).toDouble()) * step).toFloat()

    @JvmStatic
    fun sign(x: Float): Byte = when {
        x < 0f -> -1
        x > 0f -> 1
        else -> 0
    }
}
