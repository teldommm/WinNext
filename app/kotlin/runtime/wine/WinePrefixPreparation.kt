package com.winlite.runtime.wine

import android.content.Context
import com.winlite.components.ImageFs
import com.winlite.components.content.ContentsManager
import com.winlite.components.content.D7VKManager
import com.winlite.container.Container
import com.winlite.container.Shortcut
import com.winlite.platform.DefaultVersion
import com.winlite.platform.KeyValueSet
import com.winlite.runtime.EnvVars
import com.winlite.runtime.x11.ScreenInfo
import com.winlite.storage.FileUtils
import com.winlite.storage.OnExtractFileListener
import com.winlite.storage.TarCompressorUtils
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption
import org.json.JSONObject

internal class WinePrefixPreparation(
    private val context: Context,
    private val imageFs: ImageFs,
    private val contents: ContentsManager,
    private val container: Container,
    private val shortcut: Shortcut?,
    private val wine: WineInfo,
    private val env: EnvVars
) {
    private val prefix = File(requireNotNull(container.rootDir), ".wine")
    private val windows = File(prefix, "drive_c/windows")
    private val pending = File(prefix, ".winlite-prefix-pending")
    private val recovering = pending.exists()
    private val firstBoot = recovering || container.getExtra("imgVersion").isEmpty()
    private val extractFile: OnExtractFileListener? = if (wine.isWin64) null else OnExtractFileListener { file, _ ->
        file.path.takeUnless { "system32/" in it }?.replace("syswow64/", "system32/")?.let(::File)
    }

    @Throws(IOException::class)
    fun prepare(wrapper: String, wrapperConfig: KeyValueSet, screen: ScreenInfo, gamepadMode: Int) {
        val updates = linkedMapOf<String, String?>()
        fun update(key: String, value: String, apply: () -> Unit) {
            val current = if (updates.containsKey(key)) updates[key] else container.getExtra(key, null)
            if (!recovering && value == current) return
            if (!pending.exists() && !FileUtils.writeString(pending, "preparing")) {
                throw IOException("Cannot record Wine prefix preparation")
            }
            apply()
            updates[key] = value
        }

        update("imgVersion", imageFs.version.toString()) {
            applyGeneralPatches()
            updates["graphicsDriver"] = null
            updates["desktopTheme"] = null
        }
        val components = shortcut?.getExtra("wincomponents", container.winComponents) ?: container.winComponents
        val previous = container.getExtra("wincomponents", Container.FALLBACK_WINCOMPONENTS).orEmpty()
        val plan = WineUtils.nativePreparationPlan(
            wrapper, wrapperConfig.get("version"), wrapperConfig.get("vkd3dVersion"),
            wrapperConfig.get("ddrawrapper"), components, previous, firstBoot, wine.isArm64EC
        )
        val (wrapperKey, cncConfiguration, builtinDirectory) = plan.first()
        val operations = plan.drop(1)
        update("dxwrapper", wrapperKey) {
            val restore = linkedSetOf<String>()
            fun flushRestore() {
                if (restore.isNotEmpty()) restoreDlls(restore, builtinDirectory)
                restore.clear()
            }
            for (row in operations) {
                if (row[0] != "restore" && row[0] != "component") flushRestore()
                when (row[0]) {
                    "restore" -> restore.add(row[1])
                    "asset" -> extract(row[1])
                    "content" -> applyGraphicsContent(row[1], row[2] == "d8vk")
                    "component" -> Unit
                    else -> throw IOException("Unknown Wine preparation operation: ${row[0]}")
                }
            }
            flushRestore()
        }
        if (cncConfiguration.isNotEmpty()) {
            env.put("CNC_DDRAW_CONFIG_FILE", if (wine.isWin64) cncConfiguration else
                cncConfiguration.replace("syswow64", "system32"))
        }

        update("wincomponents", components) {
            applyComponents(operations.filter { it[0] == "component" }, builtinDirectory)
        }
        val theme = container.desktopTheme
        update("desktopTheme", "$theme,$screen") {
            WineThemeManager.apply(context, WineThemeManager.ThemeInfo(theme), screen)
        }

        WineStartMenuCreator.create(context, container)
        if (!WineUtils.createDosdevicesSymlinks(container)) throw IOException("Cannot configure Wine drives")
        WineUtils.setJoystickRegistryKeys(container, gamepadMode)

        val defaultStartup = container.startupSelection.toString()
        val startup = shortcut?.getExtra("startupSelection", defaultStartup) ?: defaultStartup
        update("startupSelection", startup) { WineUtils.changeServicesStatus(container, startup) }
        if (updates.isNotEmpty()) {
            val original = updates.keys.associateWith { container.getExtra(it, null) }
            updates.forEach(container::putExtra)
            if (!container.saveSessionData()) {
                original.forEach(container::putExtra)
                throw IOException("Cannot save Wine prefix installation status")
            }
        }
        if (pending.exists() && !FileUtils.delete(pending)) {
            throw IOException("Cannot clear Wine prefix preparation status")
        }
    }

    private fun applyGeneralPatches() {
        // Extract into the selected container without following the active prefix symlink.
        val root = container.rootDir ?: throw IOException("Container root is unavailable")
        val archivedHome = root.toPath().toAbsolutePath().normalize().resolve("home/${ImageFs.USER}")
        val installed = TarCompressorUtils.extract(
            TarCompressorUtils.Type.ZSTD, context, "container_pattern_common.tzst", root
        ) { file, _ ->
            val path = file.toPath()
            if (path.startsWith(archivedHome)) root.toPath().resolve(archivedHome.relativize(path)).toFile() else null
        }
        if (!installed) throw IOException("Cannot install common container files")
        WineUtils.applySystemTweaks(context, wine, prefix)
    }

    private fun extract(asset: String) {
        val installed = if (D7VKManager.isD7VKAssetRequest(asset)) {
            D7VKManager.applyInstalled(context, contents, wine, D7VKManager.selectionFromAssetRequest(asset), windows)
        } else {
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, asset, windows, extractFile)
        }
        if (!installed) {
            throw IOException("Cannot install Wine prefix asset $asset")
        }
    }

    private fun applyGraphicsContent(entry: String, bundledD8vk: Boolean) {
        val profile = contents.getProfileByEntryName(entry)
        if (profile == null) {
            extract("dxwrapper/$entry.tzst")
            if (bundledD8vk) extract("dxwrapper/d8vk-${DefaultVersion.D8VK}.tzst")
        } else if (!contents.applyContent(profile)) {
            throw IOException("Cannot install Wine graphics component $entry")
        }
    }

    private fun applyComponents(changes: List<Array<String>>, builtinDirectory: String) {
        if (changes.isEmpty()) return
        val catalog = JSONObject(FileUtils.readString(context, "wincomponents/wincomponents.json"))
        for ((_, identifier, flag) in changes) {
            val useNative = flag == "1"
            val entries = catalog.getJSONArray(identifier)
            val libraries = List(entries.length(), entries::getString)
            if (useNative) {
                extract("wincomponents/$identifier.tzst")
            } else {
                restoreDlls(libraries.map { if (it.endsWith(".exe")) it else "$it.dll" }, builtinDirectory)
            }
            WineUtils.applyComponentRegistry(prefix, identifier, useNative, libraries)
        }
    }

    private fun restoreDlls(dlls: Collection<String>, builtinDirectory: String) {
        val root = File(imageFs.winePath, "lib/wine")
        val architectures = if (wine.isWin64) {
            listOf(builtinDirectory to "system32", "i386-windows" to "syswow64")
        } else {
            listOf("i386-windows" to "system32")
        }
        if (!root.isDirectory) throw IOException("Cannot find Wine builtin directory $root")
        WineUtils.stagePrefixChanges(windows.toPath()) { staging ->
            val changes = linkedMapOf<Path, Path?>()
            for ((sourceDirectory, destinationDirectory) in architectures) {
                val library = File(root, sourceDirectory)
                if (!library.isDirectory) continue
                for (dll in dlls) {
                    val source = File(library, dll)
                    val destination = File(windows, "$destinationDirectory/$dll").toPath()
                    if (source.isFile) {
                        Files.createDirectories(destination.parent)
                        val prepared = staging.resolve("builtin-${changes.size}")
                        if (!FileUtils.copy(source.canonicalFile, prepared.toFile())) {
                            throw IOException("Cannot stage Wine builtin $source")
                        }
                        changes[destination] = prepared
                    } else if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
                        changes[destination] = null
                    }
                }
            }
            changes
        }
    }
}
