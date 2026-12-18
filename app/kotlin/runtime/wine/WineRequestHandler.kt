package com.winlite.runtime.wine

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.winlite.storage.windows.NativeWindows

/** One instance per activity. Native code owns the listener and every accepted socket. */
class WineRequestHandler(private val activity: Activity) {
    private var handle = 0L
    @Volatile private var closed = false

    @Synchronized
    fun start() {
        if (closed || handle != 0L) return
        val owned = nativeCreate()
        if (owned == 0L) {
            Log.w(TAG, "Wine IPC listener unavailable")
            return
        }
        handle = owned
        try {
            Thread({
                try {
                    if (!nativeRun(owned)) Log.w(TAG, "Wine IPC loop stopped")
                } finally {
                    synchronized(this) {
                        nativeDestroy(owned)
                        handle = 0L
                    }
                }
            }, "WinLite-wine-ipc").start()
        } catch (failure: Throwable) {
            nativeDestroy(owned)
            handle = 0L
            throw failure
        }
    }

    @Synchronized
    fun stop() {
        if (closed) return
        closed = true
        if (handle != 0L) nativeStop(handle)
    }

    // A native callback per complete request. Clipboard operations stay in wire order.
    private fun dispatch(code: Int, payload: ByteArray): ByteArray? {
        if (closed) return null
        try {
            if (code == OPEN_URL) {
                val uri = Uri.parse(payload.toString(Charsets.UTF_8))
                if (!"https".equals(uri.scheme, ignoreCase = true) && !"http".equals(uri.scheme, ignoreCase = true)) {
                    return null
                }
                if (uri.host.isNullOrEmpty()) return null
                activity.runOnUiThread {
                    if (closed || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    try {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, uri))
                    } catch (_: RuntimeException) {
                        Log.w(TAG, "Cannot open web link")
                    }
                }
                return null
            }
            val manager = activity.getSystemService(ClipboardManager::class.java) ?: return null
            when (code) {
                WRITE_CLIPBOARD -> {
                    val text = NativeWindows.clipboardText(payload) ?: return null
                    manager.setPrimaryClip(ClipData.newPlainText("", text))
                }
                READ_CLIPBOARD -> {
                    val clip = manager.primaryClip
                    val text = if (clip == null || clip.itemCount == 0) null else clip.getItemAt(0).text
                    if (text == null) return ByteArray(0)
                    return NativeWindows.clipboardBytes(text.toString())
                }
            }
        } catch (_: RuntimeException) {
            Log.w(TAG, "Android service unavailable")
        }
        return null
    }

    private external fun nativeRun(handle: Long): Boolean

    companion object {
        init {
            System.loadLibrary("winlite_x11")
        }

        private const val TAG = "WineRequestHandler"
        private const val OPEN_URL = 1
        private const val WRITE_CLIPBOARD = 2
        private const val READ_CLIPBOARD = 3

        @JvmStatic private external fun nativeCreate(): Long
        @JvmStatic private external fun nativeStop(handle: Long)
        @JvmStatic private external fun nativeDestroy(handle: Long)
    }
}
