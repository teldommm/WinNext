package storage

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
import app.resources.R
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.Locale

class FilesProvider : DocumentsProvider() {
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
        val source = fileForDocument(sourceDocumentId)
        val sourceParent = directoryForDocument(sourceParentDocumentId)
        val targetParent = directoryForDocument(targetParentDocumentId)
        requireParent(source, sourceParent)
        val target = File(targetParent, source.name)
        return moveWithoutReplacement(source, target)
    }

    @Throws(FileNotFoundException::class)
    override fun removeDocument(documentId: String, parentDocumentId: String) {
        val target = fileForDocument(documentId)
        requireParent(target, directoryForDocument(parentDocumentId))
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
        NativeFileIndex.entries(parent)?.forEach { file ->
            if (runCatching { fileForDocument(file.absolutePath) }.isSuccess) includeFile(result, file)
        }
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
        val parent = directoryForDocument(parentDocumentId)
        val file = child(parent, displayName)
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
        val file = fileForDocument(documentId)
        if (file.canonicalFile == baseDir.canonicalFile || !file.delete()) {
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
        runCatching {
            val parent = directoryForDocument(parentDocumentId).canonicalFile.toPath()
            val child = fileForDocument(documentId).canonicalFile.toPath()
            child != parent && child.startsWith(parent)
        }.getOrDefault(false)

    @Throws(FileNotFoundException::class)
    override fun renameDocument(documentId: String, displayName: String): String {
        val file = fileForDocument(documentId)
        val parent = directoryForDocument(requireNotNull(file.parent))
        return moveWithoutReplacement(file, child(parent, displayName))
    }

    private fun directoryForDocument(id: String): File = fileForDocument(id).also {
        if (!it.isDirectory) {
            throw FileNotFoundException("Not a document directory: $id")
        }
    }

    private fun requireParent(file: File, parent: File) {
        if (file.canonicalFile == baseDir.canonicalFile || file.parentFile?.canonicalFile != parent.canonicalFile) {
            throw FileNotFoundException("Document has wrong parent: $file")
        }
    }

    private fun child(parent: File, name: String): File {
        if (name.isBlank() || name == "." || name == ".." || name.contains('/') || name.contains('\u0000')) {
            throw FileNotFoundException("Invalid document name")
        }
        return File(parent, name)
    }

    private fun moveWithoutReplacement(source: File, target: File): String {
        if (source.name == target.name && source.parentFile?.canonicalFile == target.parentFile?.canonicalFile) return source.absolutePath
        try {
            NativeFiles.renameNoReplace(
                NativeFiles.path(File(source.parentFile!!.canonicalFile, source.name)),
                NativeFiles.path(File(target.parentFile!!.canonicalFile, target.name)),
            )
        } catch (error: IOException) {
            throw FileNotFoundException("Could not move document: ${error.message}")
        }
        return target.absolutePath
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

    private fun fileForDocument(documentId: String): File {
        val file = File(documentId)
        val root = baseDir.canonicalFile.toPath()
        val path = file.canonicalFile.toPath()
        if (!enabled || !file.isAbsolute || !path.startsWith(root) ||
            !java.nio.file.Files.exists(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            throw FileNotFoundException("$documentId not found")
        }
        return file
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

        private fun mimeType(file: File): String {
            if (file.isDirectory) return Document.MIME_TYPE_DIR
            val extension = file.extension.lowercase(Locale.getDefault())
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
        }
    }
}
