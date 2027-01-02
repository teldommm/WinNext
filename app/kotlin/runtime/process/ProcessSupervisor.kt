package runtime.process

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import platform.Callback
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.abs

object ProcessSupervisor {
    init {
        System.loadLibrary("guest_runtime")
    }

    private const val TAG = "ProcessSupervisor"
    private const val EXIT_EVENT = 65536
    private const val MAX_LOG_LINE_BYTES = 16 * 1024
    private val launches = HashMap<Int, Child>()
    private val callbacks = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var sequence = 0
    private var pumping = false

    private class Child(val completion: Callback<Int>?, debug: Boolean) {
        val streams = if (debug) arrayOf(Line(), Line()) else null
    }

    private fun encode(text: String): ByteArray {
        require('\u0000' !in text) { "NUL in launch argument" }
        return text.toByteArray()
    }

    private fun pack(values: Array<out String>): ByteArray {
        val block = StringBuilder()
        for (value in values) {
            require('\u0000' !in value) { "NUL in launch argument" }
            block.append(value).append('\u0000')
        }
        return block.toString().toByteArray()
    }

    @JvmStatic
    @Synchronized
    fun launch(
        args: Array<out String>, envp: Array<out String>?, dir: File?,
        callback: Callback<Int>?, guest: Boolean, debug: Boolean,
    ): Int {
        try {
            val env = HashMap(System.getenv())
            if (envp != null) {
                for (entry in envp) {
                    val separator = entry.indexOf('=')
                    if (separator >= 0) env[entry.substring(0, separator)] = entry.substring(separator + 1)
                }
            }
            val token = if (guest) UUID.randomUUID().toString() else null
            if (token != null) env["GUEST_SESSION_TOKEN"] = token else env.remove("GUEST_SESSION_TOKEN")
            val vars = env.map { (key, value) -> "$key=$value" }.toTypedArray()
            do {
                sequence = (sequence + 1) and Int.MAX_VALUE
            } while (sequence == 0 || launches.containsKey(sequence))
            val pid = start(sequence, pack(args), pack(vars), dir?.absolutePath?.let(::encode), token?.let(::encode), debug)
            launches[sequence] = Child(callback, debug)
            if (!pumping) {
                Thread(::pump, "WinLite-processes").apply {
                    isDaemon = true
                    start()
                }
                pumping = true
            }
            return pid
        } catch (error: IOException) {
            Log.e(TAG, "Cannot start child", error)
        } catch (error: RuntimeException) {
            Log.e(TAG, "Cannot start child", error)
        }
        return -1
    }

    private fun pump() {
        val buffer = ByteArray(16384)
        while (true) {
            val event = nextEvent(buffer)
            val ticket = (event ushr 32).toInt()
            val value = event.toInt()
            // Match the class monitor acquired by the static launch method.
            val child = synchronized(ProcessSupervisor::class.java) {
                if (ticket == 0) {
                    if (launches.isEmpty()) {
                        pumping = false
                        return
                    }
                    null
                } else {
                    checkNotNull(if (value >= EXIT_EVENT) launches.remove(ticket) else launches[ticket])
                }
            } ?: continue

            if (value < EXIT_EVENT) {
                val stream = if (value < 0) 1 else 0
                checkNotNull(child.streams)[stream].append(buffer, abs(value))
            } else {
                child.streams?.forEach { it.finish() }
                child.completion?.let { completion ->
                    callbacks.launch { completion.call(value - EXIT_EVENT) }
                }
            }
        }
    }

    // Keep partial UTF-8 characters across reads and separate stdout from stderr.
    private class Line : ByteArrayOutputStream() {
        private var cr = false
        private var truncated = false

        private fun appendPart(bytes: ByteArray, start: Int, length: Int) {
            val available = MAX_LOG_LINE_BYTES - count
            val accepted = minOf(length, available)
            if (accepted > 0) write(bytes, start, accepted)
            if (accepted < length) truncated = true
        }

        fun append(bytes: ByteArray, length: Int) {
            var start = 0
            for (index in 0 until length) {
                val byte = bytes[index]
                if (byte == '\r'.code.toByte() || byte == '\n'.code.toByte()) {
                    appendPart(bytes, start, index - start)
                    if (byte != '\n'.code.toByte() || !cr) emit()
                    start = index + 1
                }
                cr = byte == '\r'.code.toByte()
            }
            appendPart(bytes, start, length - start)
        }

        fun finish() {
            if (count != 0) emit()
        }

        private fun emit() {
            val text = String(buf, 0, count, Charsets.UTF_8)
            ProcessHelper.debugLine(if (truncated) text + " [log line truncated]" else text)
            reset()
            truncated = false
        }
    }

    @JvmStatic
    @Throws(IOException::class)
    fun run(args: Array<out String>, env: Array<out String>, cwd: File, timeout: Int): Int =
        runTimed(pack(args), pack(env), encode(cwd.absolutePath), timeout)

    @JvmStatic @Throws(IOException::class)
    private external fun runTimed(args: ByteArray, env: ByteArray, cwd: ByteArray, timeout: Int): Int

    @JvmStatic @Throws(IOException::class)
    private external fun start(
        ticket: Int, args: ByteArray, env: ByteArray, cwd: ByteArray?, token: ByteArray?, debug: Boolean,
    ): Int

    @JvmStatic private external fun nextEvent(buffer: ByteArray): Long
}
