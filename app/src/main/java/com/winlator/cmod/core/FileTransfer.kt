package com.winlator.cmod.core

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.function.BooleanSupplier

object FileTransfer {
    fun interface Progress {
        fun update(bytes: Long, total: Long)
    }

    private fun resolve(file: File): File {
        val parent = file.absoluteFile.parentFile
        if (parent == null || Files.isSymbolicLink(file.toPath())) {
            throw IOException("Cannot transfer a root or symbolic link")
        }
        return File(parent.canonicalFile, file.name)
    }

    @JvmStatic
    @Throws(IOException::class)
    fun paste(
        from: File,
        to: File,
        move: Boolean,
        replace: Boolean,
        cancelled: BooleanSupplier,
        progress: Progress,
    ): Boolean {
        val source = resolve(from)
        val destination = resolve(to)
        val sourcePath = source.toPath()
        val destinationPath = destination.toPath()
        if (sourcePath.startsWith(destinationPath) || destinationPath.startsWith(sourcePath) ||
            (destination.exists() && Files.isSameFile(sourcePath, destinationPath))
        ) {
            throw IOException("Source and destination overlap")
        }
        if (cancelled.asBoolean) return false
        if (move && !destination.exists() && source.renameTo(destination)) return true

        val staging = Files.createTempDirectory(destinationPath.parent, ".winlite-").toFile()
        val copy = File(staging, "copy")
        val backup = File(staging, "previous")
        var committed = false
        try {
            val total = NativeFileIndex.transferSize(source, cancelled)
            NativeFiles.copyTree(NativeFiles.path(source), NativeFiles.path(copy), null, 0) { bytes ->
                progress.update(bytes, total)
                !cancelled.asBoolean
            }
            if (NativeFileIndex.transferSize(copy, cancelled) != total ||
                (move && NativeFileIndex.transferSize(source, cancelled) != total)
            ) {
                throw IOException("File sizes changed during transfer")
            }
            if (cancelled.asBoolean) return false

            // A late cancellation must never delete the published copy.
            if (destination.exists() && (!replace || !destination.renameTo(backup))) {
                throw IOException("Cannot replace destination")
            }
            if (!copy.renameTo(destination)) {
                if (backup.exists() && !backup.renameTo(destination)) {
                    throw IOException("Previous destination preserved at $backup")
                }
                throw IOException("Cannot publish copy")
            }
            committed = true
            if (move) NativeFiles.remove(NativeFiles.path(source), false)
            return true
        } catch (failure: IOException) {
            if (committed) throw IOException("Copy completed. Could not fully remove source.", failure)
            if (cancelled.asBoolean && !backup.exists()) return false
            throw failure
        } finally {
            // Keep the backup available if rollback failed.
            if (committed || !backup.exists()) NativeFiles.remove(NativeFiles.path(staging), false)
        }
    }
}
