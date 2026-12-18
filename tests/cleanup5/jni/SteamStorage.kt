package steam
object SteamStorage {
    init { System.loadLibrary("winlite_files_test") }
    @JvmStatic external fun removeUnchangedFile(path: ByteArray, sha1: String): Boolean
}
