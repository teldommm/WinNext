package storage

import java.io.File
import java.io.IOException
import java.io.InputStream

/** Host adapter to exactly the native store used by Android FileUtils.writeString. */
object NativeFiles {
    init { System.loadLibrary("winlite_files_test") }

    @JvmStatic external fun store(file: ByteArray, data: ByteArray?, input: InputStream?)
}

object FileUtils {
    fun writeString(file: File, data: String): Boolean = try {
        NativeFiles.store(file.absolutePath.toByteArray(), data.toByteArray(), null)
        true
    } catch (_: IOException) {
        false
    }
}
