package com.winlator.cmod.xconnector

import com.winlator.cmod.core.FileUtils
import java.io.File

class UnixSocketConfig private constructor(@JvmField val path: String) {
    companion object {
        const val SYSVSHM_SERVER_PATH = "/usr/tmp/.sysvshm/SM0"
        const val PULSE_SERVER_PATH = "/usr/tmp/.sound/PS0"
        const val XSERVER_PATH = "/usr/tmp/.X11-unix/X0"
        const val VIRGL_SERVER_PATH = "/tmp/.virgl/V0"

        @JvmStatic
        fun createSocket(rootPath: String, relativePath: String): UnixSocketConfig {
            val socketFile = File(rootPath, relativePath)
            val directory = FileUtils.getDirname(relativePath)
            if (directory.lastIndexOf('/') > 0) {
                val socketDirectory = File(rootPath, directory)
                FileUtils.delete(socketDirectory)
                socketDirectory.mkdirs()
            } else {
                socketFile.delete()
            }
            return UnixSocketConfig(socketFile.path)
        }
    }
}
