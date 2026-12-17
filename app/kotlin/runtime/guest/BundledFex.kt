package com.winlator.cmod.xenvironment.components

import com.winlator.cmod.core.OnExtractFileListener
import java.io.File
import java.io.IOException
import java.nio.file.Files

internal object BundledFex {
    const val UNIX_LIB_DIR = "usr/lib/wine/aarch64-unix"

    // Resolve the active home alias once. The extractor still checks every child with O_NOFOLLOW.
    fun physicalPrefix(root: File, container: File, requested: File): File {
        val image = root.canonicalFile.toPath()
        val home = container.canonicalFile.toPath()
        val prefix = requested.canonicalFile.toPath()
        if (Files.isSymbolicLink(container.toPath()) || !home.startsWith(image) || home == image ||
            !prefix.startsWith(home) || prefix == home
        ) {
            throw IOException("Wine prefix is outside the active container")
        }
        return root.absoluteFile.toPath().normalize().resolve(image.relativize(prefix)).toFile()
    }

    /**
     * Bundled FEXCore packages place system32 DLLs in the prefix and aarch64-unix libraries in ImageFs.
     * Flat packages carry their DLLs at the archive root.
     */
    fun layout(root: File, system32: File): OnExtractFileListener {
        val base = root.toPath().toAbsolutePath().normalize()
        val unixLibs = File(root, UNIX_LIB_DIR)
        return OnExtractFileListener { file, _ ->
            val path = file.toPath().toAbsolutePath().normalize()
            if (!path.startsWith(base)) return@OnExtractFileListener null
            val name = base.relativize(path).toString()
            when {
                name == "system32" || name == "aarch64-unix" -> null
                name.startsWith("aarch64-unix/") -> File(unixLibs, name.removePrefix("aarch64-unix/"))
                else -> File(system32, name.removePrefix("system32/"))
            }
        }
    }
}
