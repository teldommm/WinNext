package com.winlator.cmod.container

import com.winlator.cmod.core.NativeFileIndex
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** Snapshot the names the user agreed to remove. A .lnk and its generated desktop count once. */
internal object ShortcutBatch {
    class Conflict(name: String) : IOException("Shortcut already exists: $name")

    fun names(desktop: File): Set<String> {
        val path = desktop.toPath()
        if (Files.notExists(path, NOFOLLOW_LINKS)) return emptySet()
        if (!Files.isDirectory(path, NOFOLLOW_LINKS)) throw IOException("Invalid desktop $desktop")
        val entries = NativeFileIndex.entries(desktop) ?: throw IOException("Cannot read $desktop")
        val names = linkedSetOf<String>()
        for (file in entries) {
            if (file.extension != "desktop" && file.extension != "lnk") continue
            if (!Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)) throw IOException("Invalid shortcut $file")
            names.add(file.nameWithoutExtension + ".desktop")
        }
        return names
    }

    fun <T> copy(
        names: Set<String>,
        target: File,
        create: (String) -> Boolean,
        prepare: (File) -> T,
    ): List<T> {
        val existing = ShortcutBatch.names(target)
        for (name in names) {
            if (name in existing || !Files.notExists(File(target, name).toPath(), NOFOLLOW_LINKS)) throw Conflict(name)
        }
        val created = mutableListOf<File>()
        try {
            return names.map { name ->
                if (!create(name)) throw IOException("Could not copy $name")
                val file = File(target, name)
                created.add(file)
                prepare(file)
            }
        } catch (error: Throwable) {
            for (file in created.asReversed()) {
                try {
                    Files.deleteIfExists(file.toPath())
                } catch (cleanup: IOException) {
                    error.addSuppressed(cleanup)
                }
            }
            throw error
        }
    }
}
