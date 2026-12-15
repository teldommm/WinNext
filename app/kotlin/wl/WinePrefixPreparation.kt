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
        val path = file.path
        if (path.contains("system32/")) null else File(path.replace("syswow64/", "system32/"))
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
        val usesDxvk = wrapper.contains("dxvk")
        val dxvk = "dxvk-${wrapperConfig.get("version")}"
        val vkd3d = "vkd3d-${wrapperConfig.get("vkd3dVersion")}"
        val ddraw = wrapperConfig.get("ddrawrapper")
        val wrapperKey = if (usesDxvk) "$dxvk;$vkd3d;$ddraw" else wrapper
        update("dxwrapper", wrapperKey) {
            if (usesDxvk) {
                installDxvk(dxvk, vkd3d, ddraw)
            } else if (wrapper.contains("wined3d")) {
                restoreDlls(listOf("d3d10.dll", "d3d10_1.dll", "d3d10core.dll", "d3d11.dll", "d3d12.dll",
                    "d3d12core.dll", "d3d8.dll", "d3d9.dll", "dxgi.dll", "ddraw.dll", "d3dimm.dll"))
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
            val version = VERSION.findAll(dxvk).lastOrNull()
            val major = version?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val minor = version?.groupValues?.get(2)?.toIntOrNull() ?: 0
            if (major < 2 || (major == 2 && minor < 4)) extract("dxwrapper/d8vk-${DefaultVersion.D8VK}.tzst")
        }
        if (vkd3d.contains("None")) restoreDlls(listOf("d3d12.dll", "d3d12core.dll"))
        else if (!applyContent(vkd3d)) extract("dxwrapper/$vkd3d.tzst")

        extract("ddrawrapper/nglide.tzst")
        if (ddraw.equals("none", ignoreCase = true)) {
            restoreDlls(listOf("ddraw.dll", "d3dimm.dll"))
        } else {
            if (ddraw == "cnc-ddraw") env.put("CNC_DDRAW_CONFIG_FILE", "C:\\windows\\syswow64\\ddraw.ini")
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
        val previous = KeyValueSet(container.getExtra("wincomponents", Container.FALLBACK_WINCOMPONENTS))
        val registry = File(imageFs.rootDir, "${ImageFs.WINEPREFIX}/system.reg")
        val restore = ArrayList<String>()
        for ((identifier, flag) in KeyValueSet(config)) {
            if (!firstBoot && flag == previous.get(identifier)) continue
            val useNative = flag == "1"
            if (useNative) {
                extract("wincomponents/$identifier.tzst")
            } else {
                val files = catalog.getJSONArray(identifier)
                for (i in 0 until files.length()) {
                    val name = files.getString(i)
                    restore.add(if (name.endsWith(".exe")) name else "$name.dll")
                }
            }
            WineUtils.overrideWinComponentDlls(context, container, identifier, useNative)
            WineUtils.setWinComponentRegistryKeys(registry, identifier, useNative, context)
        }
        restoreDlls(restore)
    }

    private fun restoreDlls(dlls: List<String>) {
        val root = File(imageFs.winePath, "lib/wine")
        val system32 = File(root, if (wine.isArm64EC) "aarch64-windows" else "x86_64-windows")
        val syswow64 = File(root, "i386-windows")
        for (dll in dlls) {
            FileUtils.copy(File(system32, dll), File(windows, "system32/$dll"))
            FileUtils.copy(File(syswow64, dll), File(windows, "syswow64/$dll"))
        }
    }

    private companion object {
        val VERSION = Regex("""(\d+)\.(\d+)(?:\.(\d+))?""")
    }
}
