package com.winlator.cmod.xenvironment.components

import android.content.Context
import android.util.Log
import com.winlator.cmod.core.EnvVars
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.ProcessHelper
import com.winlator.cmod.core.Sha256Util
import com.winlator.cmod.core.TarCompressorUtils
import com.winlator.cmod.xconnector.UnixSocketConfig
import com.winlator.cmod.xenvironment.EnvironmentComponent
import java.io.File
import java.io.IOException

class PulseAudioComponent(
    private val socketConfig: UnixSocketConfig,
    private val guestEnv: EnvVars,
) : EnvironmentComponent() {
    private var suspended = false
    private val workingDir: File get() = File(environment.context.filesDir, RUNTIME_NAME)

    override fun start() {
        synchronized(lock) {
            stop()
            // Clear older daemons that survived the app process and may still hold an AAudio stream.
            val filesDir = environment.context.filesDir
            killStaleDaemons(filesDir)
            FileUtils.delete(File(filesDir, "pulseaudio-gn"))
            FileUtils.delete(File(filesDir, "pulseaudio"))
            pid = execPulseAudio()
            suspended = false
        }
    }

    override fun stop() {
        synchronized(lock) {
            if (pid != -1) {
                ProcessHelper.daemon(pid, File(workingDir, "pulseaudio"), true)
                pid = -1
            }
            suspended = false
        }
    }

    // Suspending the sink also stops its AAudio device stream while Wine is paused.
    fun suspend() {
        synchronized(lock) {
            if (suspended || !isDaemonAlive()) return
            suspended = execPactl("suspend-sink", "@DEFAULT_SINK@", "1")
        }
    }

    fun resume() {
        synchronized(lock) {
            if (!suspended) return
            suspended = false
            if (isDaemonAlive()) {
                execPactl("suspend-sink", "@DEFAULT_SINK@", "0")
            } else {
                Log.w(TAG, "PulseAudio daemon died in background, restarting")
                start()
            }
        }
    }

    private fun isDaemonAlive(): Boolean =
        pid != -1 && ProcessHelper.daemon(pid, File(workingDir, "pulseaudio"), false)

    private fun killStaleDaemons(filesDir: File) {
        val current = ProcessHelper.daemon(0, File(workingDir, "pulseaudio"), true)
        val old = ProcessHelper.daemon(0, File(filesDir, "pulseaudio-gn/libpulseaudio.so"), true)
        if (current || old) {
            try {
                Thread.sleep(200)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun runtimeEnv(workingDir: File): EnvVars = EnvVars().apply {
        put("LD_LIBRARY_PATH", "${File(workingDir, "modules")}:${workingDir.absolutePath}")
        put("HOME", workingDir)
        put("TMPDIR", environment.tmpDir)
        put("PULSE_SERVER", "unix:${socketConfig.path}")
        if (guestEnv.has("PULSE_LATENCY_MSEC")) put("PULSE_LATENCY_MSEC", guestEnv["PULSE_LATENCY_MSEC"])
    }

    private fun execPactl(vararg args: String): Boolean {
        val directory = workingDir
        val command = arrayOf(File(directory, "pactl").absolutePath, *args)
        try {
            val status = ProcessHelper.runTimed(command, runtimeEnv(directory).toStringArray(), directory, PACTL_TIMEOUT_MS)
            if (status == 0) return true
            Log.w(TAG, if (status < 0) "pactl timed out" else "pactl exited with $status")
        } catch (error: IOException) {
            Log.w(TAG, "pactl failed", error)
        }
        return false
    }

    private fun execPulseAudio(): Int {
        val directory = workingDir
        install(environment.context, directory)

        val api = if (guestEnv["PULSEAUDIO_API"] == "1") "1" else "0"
        val config = listOf(
            "load-module module-native-protocol-unix auth-anonymous=1 auth-cookie-enabled=0 socket=\"${socketConfig.path}\"",
            "load-module module-oboe-sink api=$api",
            "set-default-sink OboeSink",
        ).joinToString("\n")
        check(FileUtils.writeString(File(directory, "default.pa"), config)) { "Unable to write PulseAudio configuration" }

        val command = File(directory, "pulseaudio").absolutePath +
            " --system=false --disable-shm=true --fail=true" +
            " -n --file=default.pa --dl-search-path=${File(directory, "modules")}" +
            " --daemonize=false --use-pid-file=false --exit-idle-time=-1"
        return ProcessHelper.exec(command, runtimeEnv(directory).toStringArray(), directory)
    }

    private companion object {
        const val TAG = "PulseAudioComponent"
        const val RUNTIME_NAME = "pulseaudio-oboe"
        const val ASSET_NAME = "pulseaudio.tzst"
        const val PACTL_TIMEOUT_MS = 2000

        val requiredFiles = listOf(
            "pulseaudio", "pactl", "libltdl.so", "libsndfile.so", "libpulse.so",
            "libpulsecommon-17.0.so", "libpulsecore-17.0.so", "libpulse-simple.so",
            "libOpenSLES.so", "libtermux-platform-ns.so", "libc++_shared.so",
            "modules/libprotocol-native.so", "modules/module-native-protocol-unix.so",
            "modules/module-oboe-sink.so",
        )

        val lock = Any()
        var pid = -1

        fun runtimeReady(directory: File): Boolean = requiredFiles.all { name ->
            val file = File(directory, name)
            file.isFile && file.length() > 0
        } && File(directory, "pulseaudio").canExecute() && File(directory, "pactl").canExecute()

        fun install(context: Context, directory: File) {
            try {
                val digest = Sha256Util.calculate(context, ASSET_NAME)
                val marker = File(directory, ".runtime.sha256sum")
                if (runtimeReady(directory) && Sha256Util.matches(marker, digest)) return
                FileUtils.delete(directory)
                if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Cannot create PulseAudio runtime")
                if (!TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, ASSET_NAME, directory) ||
                    !runtimeReady(directory)
                ) {
                    throw IOException("Incomplete PulseAudio runtime")
                }
                Sha256Util.write(marker, digest)
            } catch (error: IOException) {
                throw IllegalStateException("Unable to install PulseAudio 17", error)
            }
        }
    }
}
