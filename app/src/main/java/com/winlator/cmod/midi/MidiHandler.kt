package com.winlator.cmod.midi

import android.content.Context
import android.content.res.AssetManager
import android.os.Process
import android.util.Log
import java.io.File
import java.io.IOException

class MidiHandler {
    private var handle = 0L

    @Synchronized
    @Throws(IOException::class)
    fun start(context: Context, name: String?) {
        if (handle != 0L) return
        if (name == null || !MidiManager.validName(name)) throw IOException("Invalid SoundFont filename")
        val bundled = MidiManager.DEFAULT_SF2_FILE == name
        val assets = if (bundled) context.assets else null
        val path = if (bundled) {
            "${MidiManager.SF2_ASSETS_DIR}/$name"
        } else {
            File(MidiManager.getSoundFontDir(context), name).absolutePath
        }
        val source = path.toByteArray()
        val thread = Thread({
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                run(handle, assets, source)
            } catch (e: IOException) {
                Log.e("MidiHandler", "MIDI output failed", e)
            } catch (e: RuntimeException) {
                Log.e("MidiHandler", "MIDI output failed", e)
            } finally {
                synchronized(this) {
                    destroy(handle)
                    handle = 0L
                }
            }
        }, "WinLite-MIDI")
        handle = create()
        try {
            thread.start()
        } catch (failure: Throwable) {
            destroy(handle)
            handle = 0L
            throw failure
        }
    }

    @Synchronized
    fun stop() {
        if (handle != 0L) signal(handle)
    }

    companion object {
        init {
            System.loadLibrary("winlite_midi")
        }

        @JvmStatic
        fun accepts(file: File): Boolean = valid(file.absolutePath.toByteArray())

        @JvmStatic
        @Throws(IOException::class)
        private external fun create(): Long

        @JvmStatic
        @Throws(IOException::class)
        private external fun run(handle: Long, assets: AssetManager?, source: ByteArray)

        @JvmStatic private external fun signal(handle: Long)
        @JvmStatic private external fun destroy(handle: Long)
        @JvmStatic private external fun valid(path: ByteArray): Boolean
    }
}
