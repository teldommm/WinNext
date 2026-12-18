package com.winlite.graphics.lsfg

import android.content.Context
import android.net.Uri
import com.winlite.storage.FileUtils
import java.io.File

object LosslessScaling {
    const val STATUS_OK = 0
    const val STATUS_NOT_INSTALLED = 1
    const val STATUS_UNREADABLE_FILE = 2
    const val STATUS_NOT_PORTABLE_EXECUTABLE = 3
    const val STATUS_MISSING_SHADERS = 4
    const val STATUS_INVALID_SHADERS = 5
    const val STATUS_CACHE_UNUSABLE = 6
    const val STATUS_TRANSLATION_FAILED = 7

    private const val STORE_DIR = "lsfg"
    private const val CACHE_FP32 = "shaders-fp32.cache"
    private const val CACHE_FP16 = "shaders-fp16.cache"
    private const val STAGED_DLL = "Lossless.staged"

    init {
        System.loadLibrary("winlite_x11")
    }

    @JvmStatic
    fun getStoreDir(context: Context): File = File(context.filesDir, STORE_DIR)

    @JvmStatic
    fun getCacheFile(context: Context, fp16: Boolean): File =
        File(getStoreDir(context), if (fp16) CACHE_FP16 else CACHE_FP32)

    @JvmStatic
    fun resolveCacheFile(context: Context, preferFp16: Boolean): File? {
        val preferred = getCacheFile(context, preferFp16)
        if (preferred.isFile) return preferred
        return getCacheFile(context, !preferFp16).takeIf { it.isFile }
    }

    @JvmStatic
    fun getStatus(context: Context, preferFp16: Boolean): Int {
        val cache = resolveCacheFile(context, preferFp16) ?: return STATUS_NOT_INSTALLED
        return nativeInspect(path(cache)) and 0xff
    }

    @JvmStatic
    @Synchronized
    fun installFrom(context: Context, dll: File?): Int {
        if (dll == null || !dll.isFile) return STATUS_NOT_INSTALLED
        val store = getStoreDir(context)
        if (!store.isDirectory && !store.mkdirs()) return STATUS_CACHE_UNUSABLE
        return nativeInstall(path(dll), path(store))
    }

    @JvmStatic
    @Synchronized
    fun installFrom(context: Context, uri: Uri?): Int {
        if (uri == null) return STATUS_NOT_INSTALLED
        val staged = File(context.cacheDir, "$STORE_DIR${File.separator}$STAGED_DLL")
        val parent = staged.parentFile
        if (parent != null && !parent.isDirectory && !parent.mkdirs()) return STATUS_CACHE_UNUSABLE

        return try {
            if (FileUtils.copy(context, uri, staged)) installFrom(context, staged) else STATUS_UNREADABLE_FILE
        } finally {
            staged.delete()
        }
    }

    private fun path(file: File): ByteArray = file.absolutePath.toByteArray()

    @JvmStatic private external fun nativeInstall(dll: ByteArray, directory: ByteArray): Int
    @JvmStatic private external fun nativeInspect(cache: ByteArray): Int
}
