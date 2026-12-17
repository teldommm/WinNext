import com.winlator.cmod.container.NativeShortcut
import com.winlator.cmod.container.ShortcutBatch
import com.winlator.cmod.core.NativeArchive
import com.winlator.cmod.core.PreparationStep
import com.winlator.cmod.core.SessionBridge
import com.winlator.cmod.core.ShutdownStep
import com.winlator.cmod.xenvironment.components.BundledFex
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

private fun fex(asset: File) {
    val root = Files.createTempDirectory(Path.of(".").toAbsolutePath().normalize(), "image")
    val home = Files.createDirectories(root.resolve("home/xuser-1"))
    val alias = Files.createSymbolicLink(root.resolve("home/xuser"), Path.of("./xuser-1"))
    val prefix = BundledFex.physicalPrefix(root.toFile(), home.toFile(), alias.resolve(".wine").toFile())
    check(prefix == home.resolve(".wine").toFile())
    val system = File(prefix, "drive_c/windows/system32")
    val unix = root.resolve(BundledFex.UNIX_LIB_DIR).toFile()
    fun install() {
        asset.inputStream().use {
            NativeArchive.extract(it, root.toFile(), NativeArchive.ZSTD, NativeArchive.BUNDLED_LINKS,
                BundledFex.layout(root.toFile(), system))
        }
        for (name in listOf("libarm64ecfex", "libwow64fex")) {
            check(File(system, "$name.dll").length() > 0 && File(unix, "$name.so").length() > 0)
        }
    }
    install()
    check(File(system, "libarm64ecfex.dll").delete())
    install()
    install()
    val custom = BundledFex.physicalPrefix(root.toFile(), home.toFile(), alias.resolve("other.wine").toFile())
    check(custom == home.resolve("other.wine").toFile())
    val other = Files.createDirectory(root.resolve("home/xuser-2"))
    val foreign = Files.createSymbolicLink(home.resolve("foreign"), other)
    check(runCatching {
        BundledFex.physicalPrefix(root.toFile(), home.toFile(), foreign.toFile())
    }.exceptionOrNull() is IOException)
    Files.move(system.toPath(), system.toPath().resolveSibling("previous"))
    Files.createSymbolicLink(system.toPath(), other)
    check(runCatching { install() }.exceptionOrNull() is IOException)
    check(other.toFile().list()?.isEmpty() == true)
    println("${asset.name} installation, retry and link checks passed")
}

private fun shortcuts() {
    val original = "[Desktop Entry]\nName=Example\nExec=wine game.exe\ncontainer_id:1\n"
    val empty = NativeShortcut.snapshotEnvironment(original, "")
    val moved = NativeShortcut.relocate(NativeShortcut.snapshotEnvironment(empty, "A=1"), 9)
    check("envVars=\n" in moved && "A=1" !in moved && NativeShortcut.parse(moved)[4] == "9")
    check("envVars=A=1" in NativeShortcut.snapshotEnvironment(original, "A=1"))
    val target = File("desktop").apply { mkdir() }
    val conflict = File(target, "B.desktop").apply { writeText("keep") }
    check(ShortcutBatch.names(File("absent")).isEmpty())
    check(runCatching { ShortcutBatch.names(conflict) }.exceptionOrNull() is IOException)
    val names = linkedSetOf("A.desktop", "B.desktop")
    var copies = 0
    fun copy(fail: Boolean) = ShortcutBatch.copy(names, target, create = {
        copies++
        File(target, it).createNewFile()
    }, prepare = {
        if (fail && it.name == "B.desktop") throw IOException("Injected copy failure")
        it.name
    })
    check(runCatching { copy(false) }.exceptionOrNull() is ShortcutBatch.Conflict)
    check(copies == 0 && conflict.readText() == "keep")
    check(conflict.delete())
    check(runCatching { copy(true) }.exceptionOrNull() is IOException && copies == 2)
    check(ShortcutBatch.names(target).isEmpty())
    val link = Files.createSymbolicLink(conflict.toPath(), Path.of("missing.desktop"))
    check(runCatching { copy(false) }.exceptionOrNull() is IOException)
    check(Files.isSymbolicLink(link))
    Files.delete(link)
    check(copy(false).toSet() == names)
    File(target, "A.lnk").createNewFile()
    check(ShortcutBatch.names(target) == names)
    println("Shortcut environment, conflicts and batch rollback passed")
}

private fun saves() {
    // Invoke the actual compiled Android declarations without loading Android UI classes.
    val manager = Class.forName("com.winlator.cmod.core.GameSaveManager")
    fun call(name: String, vararg args: Any?): Any {
        val method = manager.declaredMethods.single { it.name == name }
        method.isAccessible = true
        return checkNotNull(method.invoke(null, *args.map { if (it is String) it.encodeToByteArray() else it }.toTypedArray()))
    }
    fun rows(name: String, vararg args: Any?) =
        (call(name, *args) as Array<*>).map { (it as ByteArray).decodeToString(throwOnInvalidSequence = true) }

    val root = File("backups").absoluteFile
    for (game in listOf("Game", "Игра", "Игра🎮")) {
        val profile = File(game).absoluteFile.apply { mkdir() }
        val slot = File(profile, "slot.sav").apply { writeText("original") }
        val directory = File(root, game)
        val backup = rows("nativeBackup", profile.path, directory.path, true, 0, null, "A🎮", game, "", "")
        check(backup[0] == "1" && backup[2] == "1") { backup }
        val archive = File(backup[1])
        check(archive.isFile && archive.parentFile == directory && "🎮" in archive.name)
        rows("nativeBackup", profile.path, directory.path, true, 1, null, "B", game, "", "")
        check(rows("nativeListBackups", directory.path) == listOf(archive.name))
        slot.writeText("changed")
        check(rows("nativeRestore", profile.path, directory.path, true, archive.path, game, "", "")[0] == "1")
        check(slot.readText() == "original")
        check(call("nativeRenameBackupDirectory", root.path, game, "$game-new") == 1)
        check(File(root, "$game-new/${archive.name}").isFile)
    }
    println("UTF-8 save backup, listing, restore and rename passed")
}

fun main(args: Array<String>) {
    check(args.isNotEmpty())
    args.forEach { fex(File(it)) }
    shortcuts()
    saves()
    check(PreparationStep.DirectAudio !in SessionBridge.prepare(false))
    check(PreparationStep.DirectAudio in SessionBridge.prepare(true))
    val shutdown = SessionBridge.shutdown()
    check(shutdown.indexOf(ShutdownStep.SaveIfStopped) < shutdown.indexOf(ShutdownStep.Release))
    println("Native session plans passed")
}
