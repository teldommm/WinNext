package com.winlator.cmod.renderer

import kotlin.math.floor

class ViewTransformation {
    @JvmField var viewOffsetX = 0
    @JvmField var viewOffsetY = 0
    @JvmField var viewWidth = 0
    @JvmField var viewHeight = 0
    @JvmField var aspect = 0f
    @JvmField var sceneScaleX = 0f
    @JvmField var sceneScaleY = 0f
    @JvmField var sceneOffsetX = 0f
    @JvmField var sceneOffsetY = 0f

    @JvmOverloads
    fun update(outerWidth: Int, outerHeight: Int, innerWidth: Int, innerHeight: Int, integerScaling: Boolean = false) {
        if (outerWidth <= 0 || outerHeight <= 0 || innerWidth <= 0 || innerHeight <= 0) return
        val fit = minOf(outerWidth.toDouble() / innerWidth, outerHeight.toDouble() / innerHeight)
        val scale = if (integerScaling && fit >= 1.0) floor(fit) else fit
        aspect = scale.toFloat()
        viewWidth = maxOf(1, Math.round(innerWidth * scale).toInt())
        viewHeight = maxOf(1, Math.round(innerHeight * scale).toInt())
        viewOffsetX = (outerWidth - viewWidth) / 2
        viewOffsetY = (outerHeight - viewHeight) / 2
        sceneScaleX = viewWidth.toFloat() / outerWidth
        sceneScaleY = viewHeight.toFloat() / outerHeight
        sceneOffsetX = viewOffsetX.toFloat() * innerWidth / outerWidth
        sceneOffsetY = viewOffsetY.toFloat() * innerHeight / outerHeight
    }
}
