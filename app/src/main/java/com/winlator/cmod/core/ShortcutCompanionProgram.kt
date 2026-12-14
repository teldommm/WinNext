package com.winlator.cmod.core

import com.winlator.cmod.container.Container
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

/** Stages an optional second program for the WinHandler in the current Wine session. */
object ShortcutCompanionProgram {
    const val EXTRA_PATH = "companionExecutable"
    private const val BATCH_NAME = "winlite-companion.bat"

    @JvmStatic
    fun resolveFile(driveC: File, path: String): File {
        val (drive, relative) = NativeWindows.splitDrive(path)
        return if (drive == "c") File(driveC, relative) else File(path)
    }

    @JvmStatic
    @Throws(IOException::class)
    fun stage(container: Container, driveC: File, path: String, envVars: EnvVars): String {
        val executable = resolveFile(driveC, path)
        if (!executable.isFile || !executable.canRead()) throw IOException("Executable unavailable: $path")
        val target = executable.canonicalFile.toPath()
        val cRoot = driveC.canonicalFile.toPath()
        val (drive, root) = if (target.startsWith(cRoot)) {
            "C" to cRoot
        } else {
            mappedDrive(container, target)
                ?: throw IOException("Executable is outside the container's mapped drives: $path")
        }

        val (command, directory) = NativeWindows.companion(drive, root.relativize(target).toString())
        // Wine imports Unicode paths from the environment, while cmd reads the script in its OEM code page.
        val script = "@echo off\r\nsetlocal DisableDelayedExpansion\r\n" +
            "cd /d \"%WINLITE_COMPANION_DIR%\" || exit /b\r\n" +
            "start \"\" \"%WINLITE_COMPANION_EXE%\"\r\n"
        Files.write(File(driveC, "windows/$BATCH_NAME").toPath(), script.toByteArray(Charsets.US_ASCII))
        envVars.put("WINLITE_COMPANION_DIR", directory)
        envVars.put("WINLITE_COMPANION_EXE", command)
        return "C:\\windows\\$BATCH_NAME"
    }

    private fun mappedDrive(container: Container, target: Path): Pair<String, Path>? {
        var best: Pair<String, Path>? = null
        for ((drive, mapping) in container.drivesIterator()) {
            val letter = drive.uppercase(Locale.ROOT)
            if (letter.length != 1 || letter[0] !in 'D'..'Y') continue
            val candidate = File(mapping).canonicalFile.toPath()
            if (target.startsWith(candidate) && (best == null || candidate.nameCount > best.second.nameCount)) {
                best = letter to candidate
            }
        }
        return best
    }
}
