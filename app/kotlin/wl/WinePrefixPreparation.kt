package com.winlator.cmod.core

import android.content.Context
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.xenvironment.ImageFs
import com.winlator.cmod.xserver.ScreenInfo
import java.io.File
import java.io.IOException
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
    private val windows = File(imageFs.rootDir, "${ImageFs.WINEPREFIX}/drive_c/windows")
    private val firstBoot = container.getExtra("imgVersion").isEmpty()
    private val extractFile: OnExtractFileListener? = if (wine.isWin64) null else OnExtractFileListener { file, _ ->
        WineUtils.winePrefixExtractPath(false, file.path)?.let(::File)
    }

    @Throws(IOException::class)
    fun prepare(wrapper: String, wrapperConfig: KeyValueSet, screen: ScreenInfo, gamepadMode: Int) {
        var changed = false
        fun update(key: String, value: String, apply: () -> Unit) {
            if (value == container.getExtra(key)) return
            apply()
            container.putExtra(key, value)
            changed = true
        }

        update("imgVersion", imageFs.version.toString(), ::applyGeneralPatches)
        val usesDxvk = WineUtils.usesDxvk(wrapper)
        val dxvk = WineUtils.dxvkEntry(wrapperConfig.get("version"))
        val vkd3d = WineUtils.vkd3dEntry(wrapperConfig.get("vkd3dVersion"))
        val ddraw = wrapperConfig.get("ddrawrapper")
        val wrapperKey = WineUtils.wrapperKey(wrapper, wrapperConfig.get("version"),
            wrapperConfig.get("vkd3dVersion"), ddraw)
        update("dxwrapper", wrapperKey) {
            if (usesDxvk) {
                installDxvk(dxvk, vkd3d, ddraw)
            } else if (WineUtils.usesWined3d(wrapper)) {
                restoreDlls(WineUtils.wined3dRestoreDlls().asList())
            }
        }

        val components = shortcut?.getExtra("wincomponents", container.winComponents) ?: container.winComponents
        update("wincomponents", components) { applyComponents(components) }
        val theme = container.desktopTheme
        update("desktopTheme", "$theme,$screen") {
            WineThemeManager.apply(context, WineThemeManager.ThemeInfo(theme), screen)
        }

        WineStartMenuCreator.create(context, container)
        WineUtils.createDosdevicesSymlinks(container)
        WineUtils.setJoystickRegistryKeys(container, gamepadMode)

        val defaultStartup = container.startupSelection.toString()
        val startup = shortcut?.getExtra("startupSelection", defaultStartup) ?: defaultStartup
        update("startupSelection", startup) { WineUtils.changeServicesStatus(container, startup) }
        if (changed) container.saveData()
    }

    private fun applyGeneralPatches() {
        // Extract into the selected container without following the active prefix symlink.
        val root = container.rootDir ?: throw IOException("Container root is unavailable")
        val prefix = root.toPath().toAbsolutePath().normalize().resolve("home/xuser")
        val installed = TarCompressorUtils.extract(
            TarCompressorUtils.Type.ZSTD, context, "container_pattern_common.tzst", root
        ) { file, _ ->
            val path = file.toPath()
            if (path.startsWith(prefix)) root.toPath().resolve(prefix.relativize(path)).toFile() else null
        }
        if (!installed) throw IOException("Cannot install common container files")
        WineUtils.applySystemTweaks(context, wine)
        container.putExtra("graphicsDriver", null)
        container.putExtra("desktopTheme", null)
    }

    private fun extract(asset: String) {
        TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, asset, windows, extractFile)
    }

    private fun installDxvk(dxvk: String, vkd3d: String, ddraw: String) {
        val installedDxvk = applyContent(dxvk)
        if (!installedDxvk) {
            extract("dxwrapper/$dxvk.tzst")
            if (WineUtils.needsD8VK(dxvk)) extract("dxwrapper/d8vk-${DefaultVersion.D8VK}.tzst")
        }
        if (WineUtils.isVkd3dNone(vkd3d)) restoreDlls(WineUtils.vkd3dNoneRestoreDlls().asList())
        else if (!applyContent(vkd3d)) extract("dxwrapper/$vkd3d.tzst")

        extract("ddrawrapper/nglide.tzst")
        if (WineUtils.isDdrawNone(ddraw)) {
            restoreDlls(WineUtils.ddrawNoneRestoreDlls().asList())
        } else {
            if (WineUtils.isCncDdraw(ddraw)) env.put("CNC_DDRAW_CONFIG_FILE", "C:\\windows\\syswow64\\ddraw.ini")
            extract("ddrawrapper/$ddraw.tzst")
        }
    }

    private fun applyContent(entry: String): Boolean {
        val profile = contents.getProfileByEntryName(entry) ?: return false
        contents.applyContent(profile)
        return true
    }

    private fun applyComponents(config: String) {
        val catalog = JSONObject(FileUtils.readString(context, "wincomponents/wincomponents.json"))
        val previous = container.getExtra("wincomponents", Container.FALLBACK_WINCOMPONENTS).orEmpty()
        val registry = File(imageFs.rootDir, "${ImageFs.WINEPREFIX}/system.reg")
        val restore = ArrayList<String>()
        for (row in WineUtils.winComponentChanges(config, previous, firstBoot)) {
            val (identifier, useNativeFlag) = row.split('|')
            val useNative = useNativeFlag == "1"
            if (useNative) {
                extract("wincomponents/$identifier.tzst")
            } else {
                val files = catalog.getJSONArray(identifier)
                for (i in 0 until files.length()) {
                    val name = files.getString(i)
                    restore.add(WineUtils.winComponentDllName(name))
                }
            }
            WineUtils.overrideWinComponentDlls(context, container, identifier, useNative)
            WineUtils.setWinComponentRegistryKeys(registry, identifier, useNative, context)
        }
        restoreDlls(restore)
    }

    private fun restoreDlls(dlls: List<String>) {
        val root = File(imageFs.winePath, "lib/wine")
        val system32 = File(root, WineUtils.wineBuiltinDllDirectory(wine.isArm64EC))
        val syswow64 = File(root, "i386-windows")
        for (dll in dlls) {
            FileUtils.copy(File(system32, dll), File(windows, "system32/$dll"))
            FileUtils.copy(File(syswow64, dll), File(windows, "syswow64/$dll"))
        }
    }

}
