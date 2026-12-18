package com.winlite.runtime.process

import android.util.Log
import com.winlite.platform.Callback
import com.winlite.runtime.LaunchEnvironment
import com.winlite.runtime.guest.GuestProcesses
import com.winlite.storage.NativeFiles
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

object ProcessHelper {
    const val PRINT_DEBUG = true
    private val debugCallbacks = CopyOnWriteArrayList<Callback<in String>>()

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

    internal fun debugLine(line: String) {
        if (PRINT_DEBUG) println(line)
        for (callback in debugCallbacks) {
            try {
                callback.call(line)
            } catch (error: RuntimeException) {
                Log.e("ProcessHelper", "Log listener failed", error)
            }
        }
    }

    @JvmStatic
    fun removeAllDebugCallbacks() = debugCallbacks.clear()

    @JvmStatic
    fun addDebugCallback(callback: Callback<in String>) {
        debugCallbacks.addIfAbsent(callback)
    }

    @JvmStatic
    fun removeDebugCallback(callback: Callback<in String>) {
        debugCallbacks.remove(callback)
    }
}
