package com.winlator.cmod.core

import android.content.Context
import android.net.Uri
import android.util.Log
import com.winlator.cmod.contents.D7VKManager
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.UncheckedIOException
import java.util.function.Predicate

object TarCompressorUtils {
    enum class Type(internal val codec: Int) {
        XZ(NativeArchive.XZ),
        ZSTD(NativeArchive.ZSTD),
    }

    fun interface ExclusionFilter {
        fun shouldInclude(file: File): Boolean
    }

    fun interface OnExtractProgressListener {
        fun onProgress(progress: Int)
    }

    private class ProgressInputStream(
        input: InputStream,
        private val totalBytes: Long,
        private val listener: OnExtractProgressListener,
    ) : FilterInputStream(input) {
        private var bytesRead = 0L
        private var lastProgress = Int.MIN_VALUE

        init {
            reportProgress()
        }

        private fun reportProgress() {
            val progress = if (totalBytes > 0) minOf(100L, bytesRead * 100L / totalBytes).toInt() else -1
            if (progress != lastProgress) {
                lastProgress = progress
                listener.onProgress(progress)
            }
        }

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) {
                bytesRead++
                reportProgress()
            }
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val count = super.read(buffer, offset, length)
            if (count > 0) {
                bytesRead += count
                reportProgress()
            }
            return count
        }
    }

    @JvmStatic
    @JvmOverloads
    fun compress(type: Type, file: File, destination: File, level: Int, filter: ExclusionFilter? = null) {
        compress(type, arrayOf(file), destination, level, filter)
    }

    @JvmStatic
    fun compress(type: Type, files: Array<File>, destination: File, level: Int, filter: ExclusionFilter?) {
        create(files, destination, type.codec, level, filter)
    }

    @JvmStatic
    fun archive(files: Array<File>, destination: File, filter: ExclusionFilter?) {
        create(files, destination, NativeArchive.TAR, 0, filter)
    }

    private fun create(files: Array<File>, destination: File, codec: Int, level: Int, filter: ExclusionFilter?) {
        try {
            val predicate = filter?.let { Predicate(it::shouldInclude) }
            NativeArchive.create(files, destination, codec, level, predicate)
        } catch (e: IOException) {
            throw UncheckedIOException(e)
        }
    }

    @JvmStatic
    fun extractRegularAsset(type: Type, context: Context, asset: String, destination: File): Boolean = try {
        unpack(type, context.assets.open(asset), destination, null, NativeArchive.NO_LINKS)
    } catch (_: IOException) {
        false
    }

    @JvmStatic
    @JvmOverloads
    fun extract(
        type: Type,
        context: Context,
        assetFile: String,
        destination: File,
        listener: OnExtractFileListener? = null,
    ): Boolean {
        if (type == Type.ZSTD && D7VKManager.isD7VKAssetRequest(assetFile)) {
            return D7VKManager.applyInstalled(context, D7VKManager.selectionFromAssetRequest(assetFile), destination)
        }
        return try {
            unpack(type, context.assets.open(assetFile), destination, listener, NativeArchive.BUNDLED_LINKS)
        } catch (_: IOException) {
            false
        }
    }

    @JvmStatic
    @JvmOverloads
    fun extract(
        type: Type,
        context: Context,
        source: Uri?,
        destination: File,
        listener: OnExtractFileListener? = null,
        progressListener: OnExtractProgressListener? = null,
    ): Boolean {
        if (source == null) return false
        val path = source.toString()
        return try {
            val input: InputStream?
            val totalBytes: Long
            if (path.startsWith('/')) {
                val file = File(path)
                totalBytes = file.length()
                input = FileInputStream(file)
            } else {
                val resolver = context.contentResolver
                totalBytes = try {
                    resolver.openAssetFileDescriptor(source, "r")?.use { it.length } ?: -1
                } catch (_: IOException) {
                    -1
                }
                input = resolver.openInputStream(source)
            }
            val stream = if (progressListener != null && input != null) {
                ProgressInputStream(input, totalBytes, progressListener)
            } else input

            val result = unpack(type, stream, destination, listener, NativeArchive.INTERNAL_LINKS)
            if (result) progressListener?.onProgress(100)
            result
        } catch (_: FileNotFoundException) {
            false
        }
    }

    @JvmStatic
    @JvmOverloads
    fun extract(
        type: Type,
        source: File?,
        destination: File,
        listener: OnExtractFileListener? = null,
    ): Boolean {
        if (source == null || !source.isFile) return false
        return try {
            unpack(type, FileInputStream(source), destination, listener, NativeArchive.INTERNAL_LINKS)
        } catch (_: FileNotFoundException) {
            false
        }
    }

    private fun unpack(type: Type, source: InputStream?, destination: File, listener: OnExtractFileListener?, links: Int): Boolean {
        if (source == null) return false
        return try {
            source.use { NativeArchive.extract(it, destination, type.codec, links, listener) }
            true
        } catch (e: IOException) {
            Log.w("TarCompressorUtils", "Archive extraction failed", e)
            false
        }
    }
}
