package com.winlite.runtime.process

import com.winlite.container.Container
import com.winlite.runtime.EnvVars
import com.winlite.storage.windows.NativeWindows
import java.io.File
import java.io.IOException

/** Stages an optional second program for the WinHandler in the current Wine session. */
object ShortcutCompanionProgram {
    const val EXTRA_PATH = "companionExecutable"

    init {
        System.loadLibrary("winlite_core")
    }

    @JvmStatic
    fun resolveFile(driveC: File, path: String): File {
        val (drive, relative) = NativeWindows.splitDrive(path)
        return if (drive == "c") File(driveC, relative) else File(path)
    }

    @JvmStatic
    @Throws(IOException::class)
    fun stage(container: Container, driveC: File, path: String, envVars: EnvVars): String {
        val staged = nativeStage(driveC.path, path, container.drives)
            ?: throw IOException("Executable unavailable or outside the container's mapped drives: $path")
        envVars.put("WINLITE_COMPANION_DIR", staged[2])
        envVars.put("WINLITE_COMPANION_EXE", staged[1])
        return staged[0]
    }

    @JvmStatic
    private external fun nativeStage(driveC: String, target: String, drives: String): Array<String>?
}
