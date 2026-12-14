package com.winlator.cmod.xenvironment.components

import android.content.Context
import android.util.Log
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.Sha256Util
import com.winlator.cmod.core.TarCompressorUtils
import com.winlator.cmod.xenvironment.EnvironmentComponent
import java.io.File
import java.io.IOException

class ALSAComponent : EnvironmentComponent() {
    override fun start() {
        check(install(environment.context, environment.imageFs.rootDir)) { "Unable to install ALSA–Oboe" }
    }

    override fun stop() {
        // The guest owns the Oboe streams.
    }

    companion object {
        private const val ASSET = "alsa.tzst"
        private val files = listOf(
            "usr/lib/alsa-lib/libasound_module_pcm_android_alsa.so",
            "usr/lib/libOpenSLES.so",
            "usr/lib/libtermux-platform-ns.so",
            "usr/share/alsa/alsa.conf",
            "usr/etc/alsa/conf.d/android_alsa.conf",
        )
        private val oldServerFiles = listOf(
            "usr/lib/alsa-lib/libasound_module_pcm_android_aserver.so",
            "usr/lib/libasound_module_pcm_android_aserver.so",
            "usr/etc/alsa/conf.d/android_aserver.conf",
            "usr/share/alsa/android_aserver.conf",
            "usr/lib/libpulseaudio.so",
            "usr/lib/libpulsecore-13.0.so",
            "usr/etc/pulse/daemon.conf",
            "usr/etc/pulse/default.pa",
            "usr/etc/pulse/system.pa",
        )

        private fun installed(root: File): Boolean = files.all { path ->
            val file = File(root, path)
            file.isFile && file.length() > 0
        }

        @JvmStatic
        @Synchronized
        fun install(context: Context, root: File): Boolean = try {
            val digest = Sha256Util.calculate(context, ASSET)
            val marker = File(root, "usr/lib/alsa-lib/.alsa-oboe.sha256sum")
            if (!installed(root) || !Sha256Util.matches(marker, digest)) {
                if (!TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, ASSET, root) ||
                    !installed(root)
                ) {
                    throw IOException("Incomplete ALSA–Oboe installation")
                }
                Sha256Util.write(marker, digest)
            }
            for (path in oldServerFiles) {
                val file = File(root, path)
                if ((file.exists() || FileUtils.isSymlink(file)) && !FileUtils.delete(file)) {
                    throw IOException("Could not remove $path")
                }
            }
            true
        } catch (error: IOException) {
            Log.e("ALSAComponent", "Could not update ImageFS audio files", error)
            false
        }
    }
}
