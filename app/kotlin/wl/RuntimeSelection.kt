package com.winlator.cmod.core

import android.content.Context
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.contentdialog.DXVKConfig
import com.winlator.cmod.contents.ContentProfile
import com.winlator.cmod.contents.ContentsManager
import java.io.File

internal object RuntimeSelection {
    init {
        System.loadLibrary("ludashix11")
    }

    data class Translators(
        val emulator32: String,
        val emulator64: String,
        val explicitEmulator64: Boolean,
        val boxVersion: String,
        val fexVersion: String,
        val boxPreset: String,
        val fexPreset: String
    )

    data class Graphics(
        val driver: String,
        val driverConfig: String,
        val wrapper: String,
        val wrapperConfig: String
    )

    data class Target(val containerId: Int, val shortcutName: String?)

    @JvmStatic
    fun target(containerId: Int, shortcutName: String?, shortcutPath: String?): Target {
        if (shortcutPath.isNullOrEmpty() || (containerId != 0 && !shortcutName.isNullOrEmpty())) {
            return Target(containerId, shortcutName)
        }
        val metadata = Shortcut.Metadata(File(shortcutPath))
        return Target(
            if (containerId == 0) metadata.containerId else containerId,
            if (shortcutName.isNullOrEmpty()) metadata.name else shortcutName
        )
    }

    @JvmStatic
    fun wine(context: Context, contents: ContentsManager, runtimeId: String): WineInfo {
        val main = WineInfo.MAIN_WINE_VERSION
        val mainId = main.identifier()
        fun bundled() = WineInfo(main.type, main.version, main.arch,
            ProtonPackageManager.getInstallDir(context, mainId).path)

        if (runtimeId.isEmpty() || runtimeId == mainId) return bundled()

        val profile = contents.getProfileByEntryName(runtimeId)?.takeIf {
            it.type == ContentProfile.ContentType.CONTENT_TYPE_WINE ||
                it.type == ContentProfile.ContentType.CONTENT_TYPE_PROTON
        }
        val identifier = if (profile == null) runtimeId else runtimeId.substringBeforeLast('-').lowercase()
        val parsed = NativeFileIndex.runtime(identifier) ?: return bundled()
        val installed = profile?.takeIf { it.remoteUrl == null }
            ?: profile?.let {
                contents.getInstalledProfiles(it.type).firstOrNull { candidate ->
                    ContentsManager.getEntryName(candidate) == runtimeId
                }
            }
        val path = when {
            installed != null -> ContentsManager.getInstallDir(context, installed).path
            context.resources.getStringArray(R.array.wine_entries).any { it.contains(identifier) } ||
                ProtonPackageManager.isInstalled(context, identifier) ->
                ProtonPackageManager.getInstallDir(context, identifier).path
            else -> ""
        }
        return WineInfo(parsed[0], parsed[1], parsed[2], parsed[3], path)
    }

    @JvmStatic
    fun translators(arm64: Boolean, container: Container, shortcut: Shortcut?): Translators {
        val settings = arrayOf(
            "emulator" to container.emulator,
            Container.EXTRA_EMULATOR64 to container.getExtra(Container.EXTRA_EMULATOR64),
            "box64Version" to container.box64Version,
            "fexcoreVersion" to container.getFEXCoreVersion(),
            "box64Preset" to container.box64Preset,
            "fexcorePreset" to container.getFEXCorePreset()
        )
        val resolved = nativeTranslators(
            arm64,
            settings.map { it.second.orEmpty() }.toTypedArray(),
            shortcut?.let { source ->
                settings.map { source.getExtra(it.first, null) }.toTypedArray()
            }
        )
        return Translators(resolved[0], resolved[1], resolved[2] == "1",
            resolved[3], resolved[4], resolved[5], resolved[6])
    }

    fun storedEmulator(arm64: Boolean, choice: String): String =
        if (nativeEmulator32(arm64, choice) == Container.DEFAULT_EMULATOR) Container.DEFAULT_EMULATOR else "Box64"

    @JvmStatic
    fun graphics(arm64: Boolean, container: Container, shortcut: Shortcut?): Graphics {
        fun configured(key: String, base: String): String = shortcut?.getExtra(key, base) ?: base
        val baseWrapper = container.getDXWrapperConfig()
        return Graphics(
            configured("graphicsDriver", container.graphicsDriver),
            configured("graphicsDriverConfig", container.graphicsDriverConfig),
            configured("dxwrapper", container.getDXWrapper()),
            wrapperConfig(arm64, configured("dxwrapperConfig", baseWrapper), baseWrapper)
        )
    }

    fun wrapperConfig(arm64: Boolean, selected: String, container: String): String {
        if (arm64) return selected
        val config = DXVKConfig.parseConfig(selected)
        val base = DXVKConfig.parseConfig(container)
        var changed = false
        for ((key, fallback) in listOf("version" to DefaultVersion.DXVK, "vkd3dVersion" to DefaultVersion.VKD3D)) {
            val saved = config.get(key)
            val version = compatibleWrapper(arm64, saved, base.get(key), fallback)
            if (version != saved) {
                config.put(key, version)
                changed = true
            }
        }
        return if (changed) config.toString() else selected
    }

    @JvmStatic
    fun installedTranslator(contents: ContentsManager, type: ContentProfile.ContentType,
                            version: String): ContentProfile? {
        val profiles = contents.getInstalledProfiles(type)
        if (profiles.isEmpty()) return null
        val match = nativeInstalledTranslator(
            "$type-$version",
            version,
            profiles.map(ContentsManager::getEntryName).toTypedArray(),
            profiles.map { it.verName.orEmpty() }.toTypedArray(),
            profiles.map { it.verCode }.toIntArray()
        )
        return profiles.getOrNull(match)
    }

    @JvmStatic
    private external fun nativeInstalledTranslator(
        entry: String, version: String, entries: Array<String>, versions: Array<String>, revisions: IntArray
    ): Int

    @JvmStatic
    private external fun compatibleWrapper(arm64: Boolean, selected: String, container: String, fallback: String): String

    @JvmStatic
    private external fun nativeTranslators(
        arm64: Boolean,
        container: Array<String>,
        shortcut: Array<String?>?
    ): Array<String>

    @JvmStatic
    private external fun nativeEmulator32(arm64: Boolean, choice: String): String
}
