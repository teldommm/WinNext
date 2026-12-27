package runtime

import android.content.Context
import components.ProtonPackageManager
import components.content.ContentProfile
import components.content.ContentsManager
import container.Container
import container.Shortcut
import platform.DefaultVersion
import runtime.wine.WineInfo
import storage.NativeFileIndex
import java.io.File

internal object RuntimeSelection {
    init {
        System.loadLibrary("guest_runtime")
    }

    data class Translators(
        val emulator32: String,
        val emulator64: String,
        val explicitEmulator64: Boolean,
        val boxVersion: String,
        val fexVersion: String,
        val boxPreset: String,
        val fexPreset: String,
        val crossPreset: String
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
            shortcutName?.takeIf(String::isNotEmpty) ?: metadata.name,
        )
    }

    @JvmStatic
    fun wine(context: Context, contents: ContentsManager, runtimeId: String): WineInfo {
        val main = WineInfo.MAIN_WINE_VERSION
        val mainId = main.identifier()
        val bundledPath = if (ProtonPackageManager.isInstalled(context, mainId))
            ProtonPackageManager.getInstallDir(context, mainId).path else ""
        val profile = contents.getProfileByEntryName(runtimeId)?.takeIf {
            it.type == ContentProfile.ContentType.CONTENT_TYPE_WINE ||
                it.type == ContentProfile.ContentType.CONTENT_TYPE_PROTON
        }
        val identifier = nativeWineIdentifier(runtimeId, mainId, profile != null)
        val parsed = if (identifier.isEmpty()) null else NativeFileIndex.runtime(identifier)
        val profileRemote = profile?.remoteUrl != null
        val installedCandidates = if (profile == null) emptyArray<String>() else contents.getInstalledProfiles(profile.type)
            .map { ContentsManager.getEntryName(it) + "\t" + ContentsManager.getInstallDir(context, it).path }
            .toTypedArray()
        val wineEntries = arrayOf(ProtonPackageManager.DEFAULT_IDENTIFIER)
        val protonInstalled = identifier.isNotEmpty() && ProtonPackageManager.isInstalled(context, identifier)
        val result = nativeSelectWine(
            runtimeId, mainId, main.type, main.version, main.arch, bundledPath,
            profile != null, profileRemote,
            if (profile != null) ContentsManager.getEntryName(profile) else "",
            if (profile != null && !profileRemote) ContentsManager.getInstallDir(context, profile).path else "",
            installedCandidates, wineEntries, protonInstalled,
            if (identifier.isEmpty()) "" else ProtonPackageManager.getInstallDir(context, identifier).path,
            parsed
        )
        return WineInfo(result[0], result[1], result[2].ifEmpty { null }, result[3], result[4])
    }

    @JvmStatic
    fun translators(arm64: Boolean, container: Container, shortcut: Shortcut?): Translators {
        val settings = arrayOf(
            "emulator" to container.emulator,
            Container.EXTRA_EMULATOR64 to container.getExtra(Container.EXTRA_EMULATOR64),
            "box64Version" to container.box64Version,
            "fexcoreVersion" to container.fexCoreVersion,
            "box64Preset" to container.box64Preset,
            "fexcorePreset" to container.fexCorePreset
        )
        val resolved = nativeTranslators(
            arm64,
            settings.map { it.second.orEmpty() }.toTypedArray(),
            shortcut?.let { source ->
                settings.map { source.getExtra(it.first, null) }.toTypedArray()
            }
        )
        return Translators(resolved[0], resolved[1], resolved[2] == "1",
            resolved[3], resolved[4], resolved[5], resolved[6],
            shortcut?.getExtra("cross86Preset").orEmpty().ifBlank { container.cross86Preset })
    }

    fun storedEmulator(arm64: Boolean, choice: String): String = nativeStoredEmulator(arm64, choice)

    @JvmStatic
    fun graphics(arm64: Boolean, container: Container, shortcut: Shortcut?): Graphics {
        val resolved = nativeSelectGraphics(
            arm64,
            container.graphicsDriver, container.graphicsDriverConfig, container.dxWrapper, container.dxWrapperConfig,
            shortcut?.getExtra("graphicsDriver", null),
            LaunchOverrides.graphics(container.graphicsDriverConfig, shortcut?.getExtra("graphicsDriverConfig", null)),
            shortcut?.getExtra("dxwrapper", null),
            LaunchOverrides.merge(container.dxWrapperConfig, shortcut?.getExtra("dxwrapperConfig", null), ','),
            Container.DEFAULT_DXWRAPPERCONFIG, DefaultVersion.DXVK, DefaultVersion.VKD3D
        )
        return Graphics(resolved[0], resolved[1], resolved[2], resolved[3])
    }

    fun wrapperConfig(arm64: Boolean, selected: String, container: String): String {
        if (arm64) return selected
        return nativeWrapperConfig(
            selected, container, Container.DEFAULT_DXWRAPPERCONFIG, DefaultVersion.DXVK, DefaultVersion.VKD3D
        )
    }

    /** ARM64EC x86-64 translator choice: the wanted DLL and whether the current value must change. */
    @JvmStatic
    fun selectX64Translator(cross86: Boolean, explicitEmulator64: Boolean, current: String): Pair<String, Boolean> {
        val resolved = nativeSelectX64Translator(cross86, explicitEmulator64, current)
        return resolved[0] to (resolved[1] == "1")
    }

    @JvmStatic
    fun normalizeAudioDriver(audioDriver: String?): String = nativeNormalizeAudioDriver(audioDriver)

    @JvmStatic
    fun resolveAudioDriver(containerDriver: String, selectedDriver: String, wineIdentifier: String): String =
        nativeResolveAudioDriver(containerDriver, selectedDriver, wineIdentifier)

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
    private external fun nativeWrapperConfig(
        selected: String, container: String, defaultConfig: String, dxvkDefault: String, vkd3dDefault: String
    ): String

    @JvmStatic
    private external fun nativeSelectX64Translator(
        cross86: Boolean, explicitEmulator64: Boolean, current: String
    ): Array<String>

    @JvmStatic
    private external fun nativeTranslators(
        arm64: Boolean,
        container: Array<String>,
        shortcut: Array<String?>?
    ): Array<String>


    @JvmStatic
    private external fun nativeResolveAudioDriver(
        containerDriver: String, selectedDriver: String, wineIdentifier: String
    ): String

    @JvmStatic
    private external fun nativeNormalizeAudioDriver(audioDriver: String?): String
    @JvmStatic
    private external fun nativeWineIdentifier(runtimeId: String, mainId: String, hasProfile: Boolean): String

    @JvmStatic
    private external fun nativeSelectWine(
        runtimeId: String, mainId: String, mainType: String, mainVersion: String, mainArch: String,
        mainPath: String, hasProfile: Boolean, profileRemote: Boolean, profileEntryName: String,
        profilePath: String, installedCandidates: Array<String>, wineEntries: Array<String>,
        protonInstalled: Boolean, protonPath: String, parsed: Array<String>?
    ): Array<String>

    @JvmStatic
    private external fun nativeSelectGraphics(
        arm64: Boolean, driver: String, driverConfig: String, wrapper: String, wrapperConfig: String,
        shortcutDriver: String?, shortcutDriverConfig: String?, shortcutWrapper: String?, shortcutWrapperConfig: String?,
        defaultConfig: String, dxvkDefault: String, vkd3dDefault: String
    ): Array<String>

    @JvmStatic
    private external fun nativeStoredEmulator(arm64: Boolean, choice: String): String
}
