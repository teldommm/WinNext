package com.winlite.storage.windows

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.util.Log
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object ExeIconExtractor {
    private const val TAG = "ExeIconExtractor"

    const val ICON_SIZE = 256
    const val COVER_WIDTH = 600
    const val COVER_HEIGHT = 900

    @JvmStatic
    fun extractIcon(exeFile: File?, destinationFile: File): Boolean {
        if (exeFile == null || !exeFile.exists() || !exeFile.canRead()) {
            Log.e(TAG, "Cannot read executable: $exeFile")
            return false
        }

        val raw = extractBitmap(exeFile) ?: return false
        var scaled: Bitmap? = null
        return try {
            val icon = Bitmap.createScaledBitmap(raw, ICON_SIZE, ICON_SIZE, true)
            scaled = icon
            savePng(icon, destinationFile)
        } catch (error: Exception) {
            Log.e(TAG, "Could not save icon to $destinationFile", error)
            false
        } finally {
            if (scaled !== raw) scaled?.recycle()
            raw.recycle()
        }
    }

    /** Renders a placeholder cover from a caller-owned icon. */
    @JvmStatic
    fun saveCoverFromIcon(icon: Bitmap?, destinationFile: File): Boolean {
        if (icon == null || icon.isRecycled || icon.width <= 0 || icon.height <= 0) return false
        return try {
            val cover = buildCover(icon)
            try {
                savePng(cover, destinationFile)
            } finally {
                cover.recycle()
            }
        } catch (error: Exception) {
            Log.e(TAG, "Could not save cover to $destinationFile", error)
            false
        }
    }

    @JvmStatic
    fun extractBitmap(exeFile: File): Bitmap? = try {
        NativePe.icon(exeFile, decoder)
    } catch (error: Exception) {
        Log.e(TAG, "Could not extract icon from ${exeFile.name}", error)
        null
    }

    private fun savePng(bitmap: Bitmap, destination: File): Boolean {
        val target = destination.absoluteFile
        val directory = checkNotNull(target.parentFile)
        Files.createDirectories(directory.toPath())
        val temp = Files.createTempFile(directory.toPath(), ".winlite-icon-", ".tmp")
        try {
            val compressed = Files.newOutputStream(temp).use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            if (!compressed) return false
            Files.move(temp, target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            return true
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    private fun buildCover(icon: Bitmap): Bitmap {
        val cover = Bitmap.createBitmap(COVER_WIDTH, COVER_HEIGHT, Bitmap.Config.ARGB_8888)
        try {
            renderCover(Canvas(cover), icon)
            return cover
        } catch (error: Exception) {
            cover.recycle()
            throw error
        }
    }

    private fun renderCover(canvas: Canvas, icon: Bitmap) {
        val tiny = Bitmap.createScaledBitmap(icon, 6, 6, true)
        try {
            val background = Bitmap.createScaledBitmap(tiny, COVER_WIDTH, COVER_HEIGHT, true)
            try {
                canvas.drawBitmap(background, 0f, 0f, null)
            } finally {
                background.recycle()
            }
        } finally {
            if (tiny !== icon) tiny.recycle()
        }

        canvas.drawColor(0x99000000.toInt())
        val vignette = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                COVER_WIDTH / 2f, COVER_HEIGHT / 2f, COVER_HEIGHT * 0.72f,
                intArrayOf(0, 0x99000000.toInt()), floatArrayOf(0.35f, 1f), Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, COVER_WIDTH.toFloat(), COVER_HEIGHT.toFloat(), vignette)

        val sourceSize = maxOf(icon.width, icon.height)
        val idealSize = (COVER_WIDTH * 0.72f).toInt()
        val drawSize = if (sourceSize <= 32) maxOf(idealSize / 2, (COVER_WIDTH * 0.40f).toInt()) else idealSize
        val left = (COVER_WIDTH - drawSize) / 2
        val top = (COVER_HEIGHT - drawSize) / 2 - (COVER_HEIGHT * 0.04f).toInt()
        val bounds = Rect(left, top, left + drawSize, top + drawSize)

        var image = icon
        var size = sourceSize
        try {
            while (size * 2 < drawSize) {
                size *= 2
                val next = Bitmap.createScaledBitmap(image, size, size, true)
                if (image !== icon) image.recycle()
                image = next
            }

            val shadowOffset = maxOf(4, drawSize / 18)
            val shadowBounds = Rect(bounds).apply { offset(shadowOffset, shadowOffset) }
            val flags = Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
            val shadow = Paint(flags).apply {
                colorFilter = PorterDuffColorFilter(0xFF000000.toInt(), PorterDuff.Mode.SRC_ATOP)
                alpha = 110
            }
            canvas.drawBitmap(image, null, shadowBounds, shadow)
            canvas.drawBitmap(image, null, bounds, Paint(flags))
        } finally {
            if (image !== icon) image.recycle()
        }
    }

    private val decoder = object : NativePe.Decoder<Bitmap?> {
        override fun png(data: ByteArray): Bitmap? = BitmapFactory.decodeByteArray(data, 0, data.size)

        override fun argb(pixels: IntArray, width: Int, height: Int): Bitmap =
            Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }
}
