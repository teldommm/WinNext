package com.winlator.cmod.inputcontrols

import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** Per-session shared state for the WinLite Direct XInput DLLs. */
class DirectXInputSlots private constructor(private val directory: File) : AutoCloseable {
    private var session = 0L

    fun environmentValue(): String = (0 until SLOT_COUNT).joinToString(";") { slot ->
        "$slot=${File(directory, "pad$slot").absolutePath}"
    }

    // The writer holds this monitor across JNI, excluding close/munmap.
    fun handleLocked(): Long {
        assert(Thread.holdsLock(this))
        return session
    }

    @Synchronized
    override fun close() {
        if (session == 0L) return
        nativeClose(session)
        session = 0L
        if (!directory.delete() && directory.exists()) Log.w(TAG, "Cannot remove $directory")
    }

    companion object {
        const val ENV_SLOTS = "WINLITE_XINPUT_SLOTS"
        private const val TAG = "DirectXInput"
        private const val SLOT_COUNT = 4

        @JvmStatic
        @Throws(IOException::class)
        fun open(tmpDir: File): DirectXInputSlots {
            System.loadLibrary("winlator")
            Files.createDirectories(tmpDir.toPath())
            val directory = Files.createTempDirectory(tmpDir.toPath(), "winlite-xinput-").toFile()
            val slots = DirectXInputSlots(directory)
            try {
                slots.session = nativeOpen(directory.absolutePath.toByteArray())
                return slots
            } finally {
                if (slots.session == 0L) directory.delete()
            }
        }

        @JvmStatic
        @Throws(IOException::class)
        private external fun nativeOpen(directory: ByteArray): Long

        @JvmStatic private external fun nativeClose(session: Long)
    }
}
