package com.winlator.cmod.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.IntRange
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

object ImageUtils {
    @JvmStatic
    fun getBitmapFromUri(context: Context, uri: Uri?, options: BitmapFactory.Options?): Bitmap? {
        if (uri == null) return null
        return try {
            context.contentResolver.openInputStream(uri)?.closeAfter { stream ->
                if (options == null) BitmapFactory.decodeStream(stream)
                else BitmapFactory.decodeStream(stream, null, options)
            }
        } catch (e: IOException) {
            e.printStackTrace()
            null
        }
    }

    @JvmStatic
    fun getBitmapFromUri(context: Context, uri: Uri?): Bitmap? =
        getBitmapFromUri(context, uri, null)

    @JvmStatic
    fun getBitmapFromUri(context: Context, uri: Uri?, maxSize: Int): Bitmap? {
        if (uri == null) return null
        val options = BitmapFactory.Options()
        try {
            context.contentResolver.openInputStream(uri)?.closeAfter { stream ->
                options.inJustDecodeBounds = true
                try {
                    BitmapFactory.decodeStream(stream, null, options)
                    options.inSampleSize = sampleSize(options, maxSize)
                } finally {
                    options.inJustDecodeBounds = false
                }
            }
        } catch (e: IOException) {
            e.printStackTrace()
        }
        return getBitmapFromUri(context, uri, options)
    }

    private fun sampleSize(options: BitmapFactory.Options, maxSize: Int): Int {
        val halfSize = maxOf(options.outWidth, options.outHeight) / 2
        val limit = maxSize.coerceAtLeast(1)
        var sample = 1
        while (halfSize / sample >= limit) sample *= 2
        return sample
    }

    @JvmStatic
    fun save(
        bitmap: Bitmap,
        output: File,
        compressFormat: Bitmap.CompressFormat,
        @IntRange(from = 0, to = 100) quality: Int,
    ): Boolean = try {
        FileOutputStream(output).closeAfter { stream ->
            val saved = bitmap.compress(compressFormat, quality, stream)
            try {
                stream.flush()
            } catch (_: IOException) {
            }
            saved
        }
    } catch (e: Exception) {
        e.printStackTrace()
        false
    }

    private inline fun <T : java.io.Closeable, R> T.closeAfter(block: (T) -> R): R =
        try {
            block(this)
        } finally {
            try {
                close()
            } catch (_: IOException) {
            }
        }
}
