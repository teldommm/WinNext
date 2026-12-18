package com.winlite.graphics.gpu

import android.util.Log
import java.io.File

/**
 * Adreno turbo disables the KGSL driver's power scaling. The setting outlives the process.
 * Call [revert] on exit and [clearStale] at the start of a session.
 */
object GpuTurbo {
    const val EXTRA_ENABLED = "gpuTurbo"
    private const val TAG = "GpuTurbo"
    private const val KGSL_NODE = "/dev/kgsl-3d0"

    private val libLoaded = loadNative()
    private var supported: Boolean? = null
    private var applied = false

    private fun loadNative(): Boolean = try {
        System.loadLibrary("winlite_platform")
        true
    } catch (e: UnsatisfiedLinkError) {
        Log.w(TAG, "libwinlite_platform not loadable, GPU turbo unavailable", e)
        false
    } catch (e: SecurityException) {
        Log.w(TAG, "libwinlite_platform not loadable, GPU turbo unavailable", e)
        false
    }

    @JvmStatic
    @Synchronized
    fun isSupported(): Boolean {
        supported?.let { return it }
        val available = libLoaded && File(KGSL_NODE).exists()
        supported = available
        return available
    }

    @JvmStatic
    @Synchronized
    fun apply(on: Boolean) {
        if (!isSupported() || applied == on) return
        try {
            nativeSetTurbo(on)
            applied = on
        } catch (e: UnsatisfiedLinkError) {
            Log.w(TAG, "set turbo $on failed", e)
        }
    }

    @JvmStatic
    @Synchronized
    fun revert() {
        if (applied) apply(false)
    }

    @JvmStatic
    @Synchronized
    fun clearStale() {
        if (!isSupported()) return
        try {
            nativeSetTurbo(false)
            applied = false
        } catch (e: UnsatisfiedLinkError) {
            Log.w(TAG, "clearing turbo failed", e)
        }
    }

    @JvmStatic private external fun nativeSetTurbo(on: Boolean)
}
