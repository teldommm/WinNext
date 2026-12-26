package platform.logging

import android.util.Log
import platform.ApplicationTasks
import platform.Callback
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.io.IOException
import android.os.Process as AndroidProcess

class LogcatLogger(private val outputFile: File, private val maxBytes: Long = 0) : Callback<String?> {
    private val writerLock = Any()
    private val captureTasks = ApplicationTasks(1)
    @Volatile private var running = false
    private var logcatProcess: Process? = null
    private var captureActive = false
    private var writer: BufferedWriter? = null

    @Synchronized
    fun start() {
        if (captureActive) return

        val parent = outputFile.parentFile
        if (parent != null && !parent.isDirectory && !parent.mkdirs() && !parent.isDirectory) {
            Log.e(TAG, "Unable to create log directory: $parent")
            return
        }

        try {
            synchronized(writerLock) {
                val append = maxBytes == 0L || outputFile.length() < maxBytes
                val logWriter = BufferedWriter(FileWriter(outputFile, append))
                try {
                    logWriter.write("\n===== WinLite log session started =====")
                    logWriter.newLine()
                    logWriter.write("uid=${AndroidProcess.myUid()} pid=${AndroidProcess.myPid()}")
                    logWriter.newLine()
                    logWriter.flush()
                } catch (error: IOException) {
                    try {
                        logWriter.close()
                    } catch (closeError: IOException) {
                        error.addSuppressed(closeError)
                    }
                    throw error
                }
                writer = logWriter
            }
        } catch (error: IOException) {
            Log.e(TAG, "Unable to open WinLite log file: $outputFile", error)
            return
        }

        running = true
        captureActive = true
        captureTasks.launch(::captureLoop)
    }

    private fun captureLoop() {
        try {
            if (!running) return
            val result = runLogcat("--uid=${AndroidProcess.myUid()}")
            if (running && result != 0) {
                writeLine("===== UID logcat filter unavailable; falling back to app process =====")
                runLogcat("--pid=${AndroidProcess.myPid()}")
            }
        } catch (error: IOException) {
            Log.e(TAG, "Unable to capture WinLite logcat: $outputFile", error)
        } finally {
            synchronized(this) {
                closeWriter()
                logcatProcess = null
                captureActive = false
                running = false
            }
        }
    }

    private fun runLogcat(processFilter: String): Int {
        val process = ProcessBuilder(
            "/system/bin/logcat", "-b", "all", processFilter, "-v", "threadtime", "-T", "1"
        ).redirectErrorStream(true).start()
        synchronized(this) {
            if (!running) {
                process.destroy()
                return 0
            }
            logcatProcess = process
        }

        try {
            process.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (running) {
                    val line = reader.readLine() ?: break
                    writeLine(line)
                }
            }
            return if (running) process.waitFor() else 0
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return 0
        } finally {
            synchronized(this) {
                if (logcatProcess === process) {
                    process.destroy()
                    logcatProcess = null
                }
            }
        }
    }

    override fun call(value: String?) {
        if (running && value != null) writeLine("[process] $value")
    }

    private fun writeLine(line: String) {
        synchronized(writerLock) {
            var logWriter = writer ?: return
            try {
                if (maxBytes > 0 && outputFile.length() >= maxBytes) {
                    logWriter.close()
                    logWriter = BufferedWriter(FileWriter(outputFile, false))
                    writer = logWriter
                }
                logWriter.write(line)
                logWriter.newLine()
                logWriter.flush()
            } catch (error: IOException) {
                writer = null
                runCatching { logWriter.close() }
                Log.e(TAG, "Unable to append WinLite log line", error)
            }
        }
    }

    private fun closeWriter() {
        synchronized(writerLock) {
            val logWriter = writer ?: return
            writer = null
            try {
                logWriter.close()
            } catch (error: IOException) {
                Log.e(TAG, "Unable to close WinLite log file", error)
            }
        }
    }

    @Synchronized
    fun stop() {
        if (!running) {
            closeWriter()
            return
        }
        running = false
        logcatProcess?.destroy()
        logcatProcess = null
    }

    private companion object {
        const val TAG = "LogcatLogger"
    }
}
