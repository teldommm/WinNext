import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import storage.NativeFiles
import steam.SteamStorage

private fun Path.bytes() = toString().toByteArray()
private fun digest(text: String) = MessageDigest.getInstance("SHA-1")
    .digest(text.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }

fun main() {
    val root = Files.createTempDirectory("winnext-file-safety")
    try {
        val source = Files.writeString(root.resolve("source"), "game")
        val destination = Files.writeString(root.resolve("destination"), "mod")
        check(runCatching { NativeFiles.renameNoReplace(source.bytes(), destination.bytes()) }.isFailure)
        check(Files.readString(source) == "game" && Files.readString(destination) == "mod")
        val dangling = Files.createSymbolicLink(root.resolve("link"), root.resolve("missing"))
        check(runCatching { NativeFiles.renameNoReplace(source.bytes(), dangling.bytes()) }.isFailure)
        check(Files.isSymbolicLink(dangling) && Files.readString(source) == "game")
        val renamed = root.resolve("Source")
        NativeFiles.renameNoReplace(source.bytes(), renamed.bytes())
        check(!Files.exists(source) && Files.readString(renamed) == "game")
        check(!SteamStorage.removeUnchangedFile(destination.bytes(), digest("game")))
        check(Files.readString(destination) == "mod")
        check(!SteamStorage.removeUnchangedFile(dangling.bytes(), digest("game")))
        check(SteamStorage.removeUnchangedFile(renamed.bytes(), digest("game")))
        check(!Files.exists(renamed) && Files.readString(destination) == "mod")
        check(!SteamStorage.removeUnchangedFile(renamed.bytes(), digest("game")))
        println("JNI: conflict, dangling link, case-only rename, content ownership and repeated deletion passed")
    } finally {
        root.toFile().deleteRecursively()
    }
}
