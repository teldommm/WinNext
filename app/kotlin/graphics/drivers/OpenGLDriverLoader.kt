package com.winlite.graphics.drivers

import android.content.Context
import com.winlite.storage.FileUtils
import com.winlite.storage.TarCompressorUtils
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object OpenGLDriverLoader {
    @JvmStatic
    @Synchronized
    @Throws(IOException::class)
    fun resolve(context: Context, freedreno: Boolean): File {
        val driver = if (freedreno) "freedreno" else "zink"
        // Revise the directory name when its bundled archive changes.
        val revision = if (freedreno) "dfa64af-r6" else "e9729774"
        val gl = if (freedreno) "libGL.so.1" else "libGL.so.1.5.0"
        val gallium = if (freedreno) "libgallium-26.3.0-devel.so" else "libgallium-24.3.0.so"
        val root = File(context.filesDir, "opengl")
        Files.createDirectories(root.toPath())
        val destination = File(root, "$driver-$revision")
        if (isComplete(destination, gallium, freedreno)) return destination

        val stage = Files.createTempDirectory(root.toPath(), ".extract-").toFile()
        try {
            if (!TarCompressorUtils.extract(
                    TarCompressorUtils.Type.ZSTD, context, "graphics_driver/opengl_$driver.tzst", stage,
                )
            ) {
                throw IOException("Cannot extract $driver")
            }
            val libs = File(stage, "usr/lib")
            for (name in listOf("libGL.so", "libGL.so.1", "libGL.so.1.5.0")) {
                if (name != gl) link(libs, name, gl)
            }
            if (!freedreno) {
                link(libs, "libglapi.so", "libglapi.so.0.0.0")
                link(libs, "libglapi.so.0", "libglapi.so.0.0.0")
            }
            if (!isComplete(libs, gallium, freedreno)) throw IOException("Incomplete $driver libraries")
            if (destination.exists() && !FileUtils.delete(destination)) {
                throw IOException("Cannot replace incomplete $driver installation")
            }
            Files.move(libs.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return destination
        } finally {
            FileUtils.delete(stage)
        }
    }

    private fun link(directory: File, name: String, target: String) {
        Files.createSymbolicLink(File(directory, name).toPath(), File(target).toPath())
    }

    private fun isComplete(directory: File, gallium: String, freedreno: Boolean): Boolean =
        hasLibrary(directory, gallium) &&
            hasLibrary(directory, "libGL.so") &&
            hasLibrary(directory, "libGL.so.1") &&
            hasLibrary(directory, "libGL.so.1.5.0") &&
            (freedreno || (hasLibrary(directory, "libglapi.so") && hasLibrary(directory, "libglapi.so.0")))

    private fun hasLibrary(directory: File, name: String): Boolean {
        val file = File(directory, name)
        return file.isFile && file.length() > 0
    }
}
