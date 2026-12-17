package com.winlator.cmod.inputcontrols

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.util.LruCache
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.sqrt

internal object ButtonEdgeGradient {
    private const val MAX_MASK_DIMENSION = 256
    private const val GEOMETRY_PRECISION = 16
    private val masks = object : LruCache<Geometry, Bitmap>(2 * 1024 * 1024) {
        override fun sizeOf(key: Geometry, value: Bitmap): Int = value.byteCount
    }
    private val tints = LruCache<Int, PorterDuffColorFilter>(32)

    private data class Geometry(val width: Int, val height: Int, val radius: Int, val haloSigma: Int) {
        val sigma: Float get() = haloSigma.toFloat() / GEOMETRY_PRECISION
        val padding: Int get() = if (haloSigma == 0) 0 else ceil(sigma * 3f).toInt() + 1
    }

    @JvmStatic
    fun drawInnerHighlight(canvas: Canvas, paint: Paint, bounds: RectF, radius: Float, color: Int) {
        val alpha = color ushr 24
        if (alpha == 0 || bounds.isEmpty) return
        drawMask(canvas, paint, bounds, geometryFor(bounds, radius, 0), color, alpha)
    }

    @JvmStatic
    fun drawPressedHalo(canvas: Canvas, paint: Paint, bounds: RectF, radius: Float, sigma: Float, color: Int) {
        val alpha = color ushr 24
        val quantizedSigma = Math.round(sigma * GEOMETRY_PRECISION)
        if (alpha == 0 || quantizedSigma <= 0 || bounds.isEmpty) return

        val geometry = geometryFor(bounds, radius, quantizedSigma)
        val padding = geometry.padding.toFloat()
        bounds.inset(-padding, -padding)
        try {
            drawMask(canvas, paint, bounds, geometry, color, alpha)
        } finally {
            bounds.inset(padding, padding)
        }
    }

    private fun geometryFor(bounds: RectF, radius: Float, haloSigma: Int): Geometry = Geometry(
        Math.round(bounds.width() * GEOMETRY_PRECISION),
        Math.round(bounds.height() * GEOMETRY_PRECISION),
        Math.round(radius * GEOMETRY_PRECISION),
        haloSigma
    )

    private fun drawMask(canvas: Canvas, paint: Paint, bounds: RectF, geometry: Geometry, tintColor: Int, alpha: Int) {
        val mask = masks[geometry] ?: createMask(geometry).also { masks.put(geometry, it) }
        val color = tintColor or 0xff000000.toInt()
        val tint = tints[color] ?: PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN).also {
            tints.put(color, it)
        }

        val originalColor = paint.color
        val filterBitmap = paint.isFilterBitmap
        paint.isFilterBitmap = true
        paint.colorFilter = tint
        paint.alpha = alpha
        try {
            canvas.drawBitmap(mask, null, bounds, paint)
        } finally {
            paint.isFilterBitmap = filterBitmap
            paint.colorFilter = null
            paint.color = originalColor
        }
    }

    private fun createMask(geometry: Geometry): Bitmap {
        val width = geometry.width.toFloat() / GEOMETRY_PRECISION
        val height = geometry.height.toFloat() / GEOMETRY_PRECISION
        val padding = geometry.padding
        val maskWidth = width + 2 * padding
        val maskHeight = height + 2 * padding
        val columns = ceil(maskWidth).toInt().coerceIn(1, MAX_MASK_DIMENSION)
        val rows = ceil(maskHeight).toInt().coerceIn(1, MAX_MASK_DIMENSION)
        val halfWidth = width * 0.5f
        val halfHeight = height * 0.5f
        val halfShortSide = minOf(halfWidth, halfHeight)
        val radius = minOf(geometry.radius.toFloat() / GEOMETRY_PRECISION, halfShortSide)
        val falloff = maxOf(3f, halfShortSide * 0.42f)
        val sigma = geometry.sigma

        val pixels = IntArray(columns * rows)
        for (y in 0 until rows) {
            val dy = abs((y + 0.5f) * maskHeight / rows - maskHeight * 0.5f) - halfHeight + radius
            for (x in 0 until columns) {
                val dx = abs((x + 0.5f) * maskWidth / columns - maskWidth * 0.5f) - halfWidth + radius
                val outsideX = maxOf(dx, 0f)
                val outsideY = maxOf(dy, 0f)
                val distance = radius - sqrt(outsideX * outsideX + outsideY * outsideY) - minOf(maxOf(dx, dy), 0f)
                val alpha = if (sigma > 0f) {
                    // Signed distance is positive inside the control. Glow fades outwards.
                    if (distance >= 0.5f || distance < -3f * sigma) continue
                    val normalizedDistance = distance / sigma
                    val fade = exp(-0.5f * normalizedDistance * normalizedDistance)
                    Math.round(255 * clampUnit(0.5f - distance) * fade)
                } else {
                    val coverage = clampUnit(distance - 0.30f)
                    val fade = clampUnit(1f - (distance - 0.80f) / falloff)
                    Math.round(255 * coverage * fade * fade * (3f - 2f * fade))
                }
                pixels[y * columns + x] = (alpha shl 24) or 0x00ffffff
            }
        }
        return Bitmap.createBitmap(pixels, columns, rows, Bitmap.Config.ARGB_8888)
    }

    private fun clampUnit(value: Float): Float = value.coerceIn(0f, 1f)
}
