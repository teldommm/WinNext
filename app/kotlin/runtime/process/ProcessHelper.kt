package runtime.process

import android.util.Log
import platform.Callback
import runtime.LaunchEnvironment
import runtime.guest.GuestProcesses
import storage.NativeFiles
import java.io.File
import java.io.IOException
import java.util.ArrayDeque

object ProcessHelper {
    const val PRINT_DEBUG = true
    private const val MAX_LOG_ENTRIES = 1024
    private const val MAX_LOG_BYTES = 512 * 1024 // UTF-16 payload; entry cap also bounds queue overhead.

    private class DebugRegistration(val callback: Callback<in String>) {
        @Volatile var active = true
    }

    private class DebugLine(val text: String, val recipients: List<DebugRegistration>) {
        val bytes: Int get() = text.length * 2
    }

    private val logLock = Object()
    @Volatile private var debugCallbacks = emptyList<DebugRegistration>()
    private val logQueue = ArrayDeque<DebugLine>()
    private var queuedBytes = 0
    private var droppedLines = 0L
    private val logWorker by lazy {
        Thread(::drainDebugLines, "WinLite-process-logs").apply {
            isDaemon = true
            start()
        }
    }

    @JvmStatic
    fun killLauncher(pid: Int) {
        if (pid > 1) GuestProcesses.killLauncher(pid)
    }

    @JvmStatic
    fun hasRunningWineProcesses(): Boolean = GuestProcesses.running()

    @JvmStatic
    @JvmOverloads
    fun exec(
        command: String,
        envp: Array<out String>? = null,
        workingDir: File? = null,
        terminationCallback: Callback<Int>? = null,
    ): Int = launch(command, envp, workingDir, terminationCallback, guest = false)

    @JvmStatic
    fun execGuest(
        command: String,
        envp: Array<out String>?,
        workingDir: File?,
        callback: Callback<Int>?,
    ): Int = launch(command, envp, workingDir, callback, guest = true)

    private fun launch(
        command: String,
        envp: Array<out String>?,
        workingDir: File?,
        callback: Callback<Int>?,
        guest: Boolean,
    ): Int = ProcessSupervisor.launch(
        LaunchEnvironment.splitCommand(command), envp, workingDir, callback, guest, debugCallbacks.isNotEmpty(),
    )

    @JvmStatic
    fun daemon(pid: Int, executable: File, stop: Boolean): Boolean =
        GuestProcesses.daemon(pid, NativeFiles.path(executable), stop)

    @JvmStatic
    @Throws(IOException::class)
    fun runTimed(command: Array<out String>, envp: Array<out String>, dir: File, timeoutMs: Int): Int =
        ProcessSupervisor.run(command, envp, dir, timeoutMs)

    // Called by the native event pump. Neither logging I/O nor listeners may
    // run here: one slow listener must not hold up any child's exit event.
    internal fun debugLine(line: String) {
        synchronized(logLock) {
            val recipients = debugCallbacks
            if (recipients.isEmpty()) return
            val entry = DebugLine(line, recipients)
            // Drop newest on overflow so the already queued FIFO stays intact.
            if (logQueue.size >= MAX_LOG_ENTRIES || entry.bytes > MAX_LOG_BYTES - queuedBytes) {
                if (droppedLines < Long.MAX_VALUE) droppedLines++
            } else {
                logQueue.addLast(entry)
                queuedBytes += entry.bytes
            }
            logLock.notify()
        }
        // One daemon for the entire process; no thread or coroutine per line or child.
        logWorker
    }

    private fun drainDebugLines() {
        while (true) {
            val (entry, dropped) = synchronized(logLock) {
                while (logQueue.isEmpty() && droppedLines == 0L) {
                    try {
                        logLock.wait()
                    } catch (_: InterruptedException) {
                        // This process-wide worker is not owned by a game session.
                    }
                }
                val next = logQueue.pollFirst()
                if (next != null) queuedBytes -= next.bytes
                val lost = droppedLines
                droppedLines = 0
                next to lost
            }
            if (dropped != 0L) Log.w("ProcessHelper", "Dropped $dropped guest log lines (queue full)")
            if (entry == null) continue
            if (PRINT_DEBUG && entry.recipients.any { it.active }) println(entry.text)
            for (registration in entry.recipients) {
                // A removed registration is never revived by registering the same
                // callback again. A callback already claimed for delivery may finish.
                if (!registration.active) continue
                try {
                    registration.callback.call(entry.text)
                } catch (error: Exception) {
                    // A callback failure must not permanently stop the shared worker.
                    Log.e("ProcessHelper", "Log listener failed", error)
                }
            }
        }
    }

    @JvmStatic
    fun removeAllDebugCallbacks() {
        synchronized(logLock) {
            for (registration in debugCallbacks) registration.active = false
            debugCallbacks = emptyList()
            // Exit never waits for debug I/O. Discard queued tail when its last
            // recipient is removed; do not write it into a later session's log.
            logQueue.clear()
            queuedBytes = 0
        }
    }

    @JvmStatic
    fun addDebugCallback(callback: Callback<in String>) {
        synchronized(logLock) {
            if (debugCallbacks.none { it.callback == callback }) {
                debugCallbacks = debugCallbacks + DebugRegistration(callback)
            }
        }
    }

    @JvmStatic
    fun removeDebugCallback(callback: Callback<in String>) {
        synchronized(logLock) {
            val registration = debugCallbacks.firstOrNull { it.callback == callback } ?: return
            registration.active = false
            debugCallbacks = debugCallbacks.filterNot { it === registration }
            if (debugCallbacks.isEmpty()) {
                logQueue.clear()
                queuedBytes = 0
            }
        }
    }
}
