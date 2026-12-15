package com.winlator.cmod.core

import android.content.Context
import android.content.pm.ProviderInfo
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Point
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import androidx.preference.PreferenceManager
import com.winlator.cmod.R
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.Locale

class WinlatorFilesProvider : DocumentsProvider() {
    private lateinit var baseDir: File
    private var enabled = false

    override fun attachInfo(context: Context, info: ProviderInfo) {
        super.attachInfo(context, info)
        baseDir = context.dataDir
        enabled = PreferenceManager.getDefaultSharedPreferences(context)
            .getBoolean("enable_file_provider", true)
    }

    override fun onCreate(): Boolean = true

    @Throws(FileNotFoundException::class)
    override fun moveDocument(
        sourceDocumentId: String,
        sourceParentDocumentId: String,
        targetParentDocumentId: String,
    ): String {
        val source = File(sourceDocumentId)
        val sourceParent = File(sourceParentDocumentId)
        val targetParent = File(targetParentDocumentId)
        if (!sourceParent.exists()) throw FileNotFoundException("Source parent is not found: $sourceParentDocumentId")
        if (!source.exists()) throw FileNotFoundException("Source file not found: $sourceDocumentId")
        if (source.parentFile != sourceParent) {
            throw FileNotFoundException("Source has wrong parent: $sourceDocumentId $sourceParentDocumentId")
        }
        if (!targetParent.exists()) throw FileNotFoundException("Target file not found: $targetParentDocumentId")
        if (!targetParent.isDirectory) {
            throw FileNotFoundException("Target parent is not directory: $targetParentDocumentId")
        }

        val target = File(targetParent, source.name)
        if (target.exists()) throw FileNotFoundException("Target already exists: ${target.absolutePath}")
        if (!source.renameTo(target)) throw FileNotFoundException("Failed to move: $sourceDocumentId")
        return target.absolutePath
    }

    @Throws(FileNotFoundException::class)
    override fun removeDocument(documentId: String, parentDocumentId: String) {
        val parent = File(parentDocumentId)
        val target = File(documentId)
        if (!parent.exists()) throw FileNotFoundException("Parent does not exist: $parentDocumentId")
        if (!parent.isDirectory) throw FileNotFoundException("Parent is not directory: $parentDocumentId")
        if (!target.exists()) throw FileNotFoundException("File not found: $documentId")
        if (!target.delete()) throw FileNotFoundException("Failed to delete file: $documentId")
    }

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: ROOT_PROJECTION)
        val row = result.newRow()
        val rootId = baseDir.absolutePath
        row.add(Root.COLUMN_ROOT_ID, rootId)
        row.add(Root.COLUMN_DOCUMENT_ID, rootId)
        row.add(Root.COLUMN_SUMMARY, null)
        row.add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_SEARCH or Root.FLAG_SUPPORTS_IS_CHILD)
        row.add(Root.COLUMN_TITLE, requireNotNull(context).getString(R.string.app_name))
        row.add(Root.COLUMN_MIME_TYPES, "*/*")
        row.add(Root.COLUMN_AVAILABLE_BYTES, baseDir.freeSpace)
        row.add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
        return result
    }

    @Throws(FileNotFoundException::class)
    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DOCUMENT_PROJECTION)
        if (!enabled) throw FileNotFoundException()
        includeFile(result, fileForDocument(documentId), documentId)
        return result
    }

    @Throws(FileNotFoundException::class)
    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val result = MatrixCursor(projection ?: DOCUMENT_PROJECTION)
        val parent = fileForDocument(parentDocumentId)
        NativeFileIndex.entries(parent)?.forEach { includeFile(result, it) }
        return result
    }

    @Throws(FileNotFoundException::class)
    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
        ParcelFileDescriptor.open(fileForDocument(documentId), ParcelFileDescriptor.parseMode(mode))

    @Throws(FileNotFoundException::class)
    override fun openDocumentThumbnail(
        documentId: String,
        sizeHint: Point,
        signal: CancellationSignal?,
    ): AssetFileDescriptor {
        val file = fileForDocument(documentId)
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(descriptor, 0, file.length())
    }

    @Throws(FileNotFoundException::class)
    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val parent = File(parentDocumentId)
        var file = File(parent, displayName)
        var suffix = 2
        while (file.exists()) {
            file = File(parent, "$displayName (${suffix++})")
        }

        val message = "Failed to create document with id ${file.path}"
        val created = try {
            if (mimeType == Document.MIME_TYPE_DIR) file.mkdir() else file.createNewFile()
        } catch (_: IOException) {
            throw FileNotFoundException(message)
        }
        if (!created) throw FileNotFoundException(message)
        return file.path
    }

    @Throws(FileNotFoundException::class)
    override fun deleteDocument(documentId: String) {
        if (!fileForDocument(documentId).delete()) {
            throw FileNotFoundException("Failed to delete document with id $documentId")
        }
    }

    @Throws(FileNotFoundException::class)
    override fun getDocumentType(documentId: String): String = mimeType(fileForDocument(documentId))

    @Throws(FileNotFoundException::class)
    override fun querySearchDocuments(rootId: String, query: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DOCUMENT_PROJECTION)
        val parent = fileForDocument(rootId)
        try {
            val root = parent.canonicalFile
            if (root.toPath().startsWith(baseDir.canonicalFile.toPath())) {
                for (file in NativeFileIndex.documents(root, query)) includeFile(result, file)
            }
        } catch (unavailable: IOException) {
            throw FileNotFoundException(unavailable.message)
        }
        return result
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean =
        documentId.startsWith(parentDocumentId)

    @Throws(FileNotFoundException::class)
    override fun renameDocument(documentId: String, displayName: String): String {
        val file = File(documentId)
        if (!file.exists()) throw FileNotFoundException("File not found: $documentId")
        val renamed = File(file.parentFile, displayName)
        if (!file.renameTo(renamed)) throw FileNotFoundException("Failed to rename document with id $documentId")
        return renamed.absolutePath
    }

    private fun includeFile(result: MatrixCursor, file: File, documentId: String = file.absolutePath) {
        if (!enabled) throw FileNotFoundException()

        var flags = 0
        if (file.canWrite()) {
            flags = Document.FLAG_SUPPORTS_RENAME or
                if (file.isDirectory) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE
        }
        if (file.parentFile?.canWrite() == true) flags = flags or Document.FLAG_SUPPORTS_DELETE

        val mimeType = mimeType(file)
        if (mimeType.startsWith("image/")) flags = flags or Document.FLAG_SUPPORTS_THUMBNAIL

        val row = result.newRow()
        row.add(Document.COLUMN_DOCUMENT_ID, documentId)
        row.add(Document.COLUMN_DISPLAY_NAME, file.name)
        row.add(Document.COLUMN_SIZE, file.length())
        row.add(Document.COLUMN_MIME_TYPE, mimeType)
        row.add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
        row.add(Document.COLUMN_FLAGS, flags)
        row.add(Document.COLUMN_ICON, R.mipmap.ic_launcher)
    }

    companion object {
        private val ROOT_PROJECTION = arrayOf(
            Root.COLUMN_ROOT_ID,
            Root.COLUMN_MIME_TYPES,
            Root.COLUMN_FLAGS,
            Root.COLUMN_ICON,
            Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY,
            Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_AVAILABLE_BYTES,
        )
        private val DOCUMENT_PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
            Document.COLUMN_SIZE,
        )

        private fun fileForDocument(documentId: String): File {
            val file = File(documentId)
            if (!file.exists()) throw FileNotFoundException("${file.absolutePath} not found")
            return file
        }

        private fun mimeType(file: File): String {
            if (file.isDirectory) return Document.MIME_TYPE_DIR
            val extension = file.extension.lowercase(Locale.getDefault())
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
        }
    }
}
