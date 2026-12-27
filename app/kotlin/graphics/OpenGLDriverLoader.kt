package graphics

import android.content.Context
import storage.FileUtils
import storage.TarCompressorUtils
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object OpenGLDriverLoader {
    @JvmStatic
    @Synchronized
    @Throws(IOException::class)
    fun resolve(context: Context, driver: String): File {
        val revision = when (driver) {
            "zink" -> GraphicsVersions.OPENGL_ZINK.take(16)
            "freedreno" -> "dfa64af-r6"
            "gladio" -> GraphicsVersions.OPENGL_GLADIO.take(16)
            else -> throw IOException("Unknown OpenGL driver: $driver")
        }
        val gl = if (driver == "zink") "libGL.so.1.5.0" else "libGL.so.1"
        val root = File(context.filesDir, "opengl")
        Files.createDirectories(root.toPath())
        val destination = File(root, "$driver-$revision")
        if (isComplete(destination, driver)) return destination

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
            if (driver == "zink") {
                link(libs, "libglapi.so", "libglapi.so.0.0.0")
                link(libs, "libglapi.so.0", "libglapi.so.0.0.0")
            }
            if (!isComplete(libs, driver)) throw IOException("Incomplete $driver libraries")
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

    private fun isComplete(directory: File, driver: String): Boolean {
        if (!hasLibrary(directory, "libGL.so") || !hasLibrary(directory, "libGL.so.1") ||
            !hasLibrary(directory, "libGL.so.1.5.0")) return false
        return when (driver) {
            "gladio" -> true
            "freedreno" -> hasLibrary(directory, "libgallium-26.3.0-devel.so")
            "zink" -> hasLibrary(directory, "libgallium-24.3.0.so") &&
                hasLibrary(directory, "libglapi.so") && hasLibrary(directory, "libglapi.so.0")
            else -> false
        }
    }

    private fun hasLibrary(directory: File, name: String): Boolean {
        val file = File(directory, name)
        return file.isFile && file.length() > 0
    }
}
