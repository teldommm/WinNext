package storage
object NativeFiles {
    init { System.loadLibrary("winlite_files_test") }
    @JvmStatic external fun renameNoReplace(from: ByteArray, to: ByteArray)
}
