package runtime.process

import app.resources.R
import ui.uiStr
import container.Container
import runtime.EnvVars
import storage.windows.NativeWindows
import java.io.File
import java.io.IOException

/** Stages an optional second program for the WinHandler in the current Wine session. */
object ShortcutCompanionProgram {
    const val EXTRA_PATH = "companionExecutable"

    init {
        System.loadLibrary("guest_runtime")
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
            ?: throw IOException(uiStr(R.string.ui_executable_unavailable_or_outside_the_container_s, path))
        envVars.put("GUEST_COMPANION_DIR", staged[2])
        envVars.put("GUEST_COMPANION_EXE", staged[1])
        return staged[0]
    }

    @JvmStatic
    private external fun nativeStage(driveC: String, target: String, drives: String): Array<String>?
}
