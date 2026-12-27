package storage

import app.resources.R
import ui.uiStr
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
            throw IOException(uiStr(R.string.ui_cannot_transfer_a_root_or_symbolic_link))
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
            throw IOException(uiStr(R.string.ui_source_and_destination_overlap))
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
                throw IOException(uiStr(R.string.ui_file_sizes_changed_during_transfer))
            }
            if (cancelled.asBoolean) return false

            // A late cancellation must never delete the published copy.
            if (destination.exists() && (!replace || !destination.renameTo(backup))) {
                throw IOException(uiStr(R.string.ui_cannot_replace_destination))
            }
            if (!copy.renameTo(destination)) {
                if (backup.exists() && !backup.renameTo(destination)) {
                    throw IOException(uiStr(R.string.ui_previous_destination_preserved_at, backup))
                }
                throw IOException(uiStr(R.string.ui_cannot_publish_copy))
            }
            committed = true
            if (move) NativeFiles.remove(NativeFiles.path(source), false)
            return true
        } catch (failure: IOException) {
            if (committed) throw IOException(uiStr(R.string.ui_copy_completed_could_not_fully_remove_source), failure)
            if (cancelled.asBoolean && !backup.exists()) return false
            throw failure
        } finally {
            // Keep the backup available if rollback failed.
            if (committed || !backup.exists()) NativeFiles.remove(NativeFiles.path(staging), false)
        }
    }
}
