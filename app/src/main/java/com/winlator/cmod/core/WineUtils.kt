package com.winlator.cmod.core

import android.content.Context
import android.util.Log
import com.winlator.cmod.container.Container
import java.io.File
import java.io.IOException
import java.util.Locale
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption

object WineUtils {
    init {
        System.loadLibrary("winlite_core")
    }

    private const val SYSTEM_TWEAKS = 0
    private const val COMPONENT = 1
    private const val SERVICES = 2
    private const val JOYSTICKS = 3
    private const val AUDIO = 4

    @JvmStatic
    external fun nativePreparationPlan(
        wrapper: String, dxvkVersion: String, vkd3dVersion: String, ddraw: String,
        components: String, previousComponents: String, firstBoot: Boolean, arm64EC: Boolean,
    ): Array<Array<String>>

    @JvmStatic
    private external fun nativeRegistryPlan(
        update: Int, option: Int, selection: String, libraries: Array<String>?,
    ): Array<Array<String>>

    @JvmStatic
    fun createDosdevicesSymlinks(container: Container): Boolean {
        val root = container.rootDir ?: return false
        val dosdevices = File(root, ".wine/dosdevices").toPath()
        return try {
            if (!Files.isDirectory(dosdevices)) Files.createDirectories(dosdevices)
            val targets = linkedMapOf("c:" to "../drive_c", "z:" to "${root.path}/../..")
            for ((letter, configuredPath) in container.drivesIterator()) {
                val drive = letter.lowercase(Locale.ROOT)
                if (drive.length != 1 || drive[0] !in 'a'..'z') throw IOException("Invalid Wine drive letter: $letter")
                val target = File(configuredPath)
                val path = target.absolutePath
                if (!target.isDirectory && path.endsWith("/com.winlator.cmod/storage")) {
                    if (!target.mkdirs() && !target.isDirectory) throw IOException("Cannot create $target")
                    FileUtils.chmod(target, 505) // 0771
                }
                targets["$drive:"] = path
            }
            val existing = Files.newDirectoryStream(dosdevices).use { paths ->
                paths.filter { path ->
                    val name = path.fileName.toString()
                    name.length == 2 && name[0] in 'a'..'z' && name[1] == ':' && Files.isSymbolicLink(path)
                }.toList()
            }
            stagePrefixChanges(dosdevices.parent) { staging ->
                val changes = linkedMapOf<Path, Path?>()
                for ((name, target) in targets) {
                    val destination = dosdevices.resolve(name)
                    if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(destination)) {
                        throw IOException("Cannot replace the drive mapping $destination")
                    }
                    val targetPath = File(target).toPath()
                    if (Files.isSymbolicLink(destination) && Files.readSymbolicLink(destination) == targetPath) continue
                    val prepared = staging.resolve("drive-${changes.size}")
                    Files.createSymbolicLink(prepared, targetPath)
                    changes[destination] = prepared
                }
                for (path in existing) {
                    if (path.fileName.toString() !in targets) changes[path] = null
                }
                changes
            }
            true
        } catch (error: IOException) {
            Log.w("WineUtils", "Could not update Wine drive mappings", error)
            false
        }
    }

    /** Stages all writes and backups before applying any replacement within one prefix. */
    internal fun stagePrefixChanges(parent: Path, prepare: (Path) -> Map<Path, Path?>) {
        val staging = Files.createTempDirectory(parent, ".winlite-stage-")
        var retainBackups = false
        try {
            val replacements = prepare(staging)
            val originals = linkedMapOf<Path, Path?>()
            for (destination in replacements.keys) {
                val original = if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
                    if (!Files.isRegularFile(destination, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(destination)) {
                        throw IOException("Cannot replace a non-file path: $destination")
                    }
                    val backup = staging.resolve("original-${originals.size}")
                    Files.copy(destination, backup, LinkOption.NOFOLLOW_LINKS, StandardCopyOption.COPY_ATTRIBUTES)
                } else null
                originals[destination] = original
            }
            val applied = arrayListOf<Path>()
            try {
                for ((destination, replacement) in replacements) {
                    publishPrefixFile(destination, replacement)
                    applied.add(destination)
                }
            } catch (error: IOException) {
                for (destination in applied.asReversed()) {
                    try {
                        publishPrefixFile(destination, originals[destination])
                    } catch (recovery: IOException) {
                        retainBackups = true
                        error.addSuppressed(recovery)
                    }
                }
                if (retainBackups) {
                    throw IOException("Wine prefix recovery files are in $staging", error)
                }
                throw error
            }
        } finally {
            if (!retainBackups) FileUtils.delete(staging.toFile())
        }
    }

    private fun publishPrefixFile(destination: Path, replacement: Path?) {
        if (replacement == null) Files.deleteIfExists(destination)
        else Files.move(replacement, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    internal fun applySystemTweaks(context: Context, wineInfo: WineInfo, prefix: File) {
        val renderer = if (wineInfo.isArm64EC) GPUInformation.getRenderer(null, context).orEmpty() else ""
        applyRegistryPlan(prefix, nativeRegistryPlan(SYSTEM_TWEAKS, if (wineInfo.isArm64EC) 1 else 0, renderer, null))
    }

    internal fun applyComponentRegistry(prefix: File, id: String, useNative: Boolean, libraries: List<String>) {
        applyRegistryPlan(prefix, nativeRegistryPlan(COMPONENT, if (useNative) 1 else 0, id, libraries.toTypedArray()))
    }

    internal fun changeServicesStatus(container: Container, startupSelection: String?) {
        val selection = startupSelection?.toByteOrNull()?.toInt() ?: 0
        applyRegistryPlan(prefix(container), nativeRegistryPlan(SERVICES, selection, "", null))
    }

    internal fun setJoystickRegistryKeys(container: Container, gamepadMode: Int) {
        applyRegistryPlan(prefix(container), nativeRegistryPlan(JOYSTICKS, gamepadMode, "", null))
    }

    internal fun applyAudioRegistry(container: Container, driver: String) {
        applyRegistryPlan(prefix(container), nativeRegistryPlan(AUDIO, 0, driver, null))
    }

    private fun prefix(container: Container): File =
        File(container.rootDir ?: throw IOException("Container root is unavailable"), ".wine")

    private fun applyRegistryPlan(prefix: File, plan: Array<Array<String>>) {
        if (plan.isEmpty()) return
        stagePrefixChanges(prefix.toPath()) { staging ->
            val changes = linkedMapOf<Path, Path?>()
            for ((hive, operations) in plan.groupBy { it[0] }) {
                val name = when (hive) {
                    "system" -> "system.reg"
                    "user" -> "user.reg"
                    else -> throw IOException("Unknown Wine registry hive: $hive")
                }
                val live = prefix.toPath().resolve(name)
                val prepared = staging.resolve(name)
                if (Files.exists(live)) Files.copy(live, prepared, StandardCopyOption.COPY_ATTRIBUTES)
                WineRegistryEditor(prepared.toFile()).use { editor ->
                    for ((_, operation, key, keyName, value) in operations) {
                        val entry = keyName.ifEmpty { null }
                        when (operation) {
                            "string" -> editor.setStringValue(key, entry, value)
                            "hex" -> editor.setHexValue(key, entry, value)
                            "font" -> editor.setHexValue(key, entry, MSLogFont.windowFont(value.toInt()))
                            "remove" -> editor.removeValue(key, entry)
                            "removeKey" -> editor.removeKey(key)
                            "existingDword" -> {
                                editor.setCreateKeyIfNotExist(false)
                                editor.setDwordValue(key, entry, value.toInt())
                            }
                            else -> throw IOException("Unknown Wine registry operation: $operation")
                        }
                    }
                }
                if (Files.isRegularFile(prepared)) changes[live] = prepared
            }
            changes
        }
    }
}
