package com.winlator.cmod.core

import android.content.Context
import com.winlator.cmod.container.Container
import com.winlator.cmod.winhandler.GamepadMode
import com.winlator.cmod.xenvironment.ImageFs
import org.json.JSONException
import org.json.JSONObject
import java.io.File

object WineUtils {
    init {
        System.loadLibrary("winlite_core")
    }

    @JvmStatic
    fun wrapperKey(wrapper: String, version: String, vkd3dVersion: String, ddrawWrapper: String): String =
        nativeWrapperKey(wrapper, version, vkd3dVersion, ddrawWrapper)

    @JvmStatic
    fun usesDxvk(wrapper: String): Boolean = nativeUsesDxvk(wrapper)

    @JvmStatic
    fun usesWined3d(wrapper: String): Boolean = nativeUsesWined3d(wrapper)

    @JvmStatic
    fun dxvkEntry(version: String): String = nativeDxvkEntry(version)

    @JvmStatic
    fun vkd3dEntry(version: String): String = nativeVkd3dEntry(version)

    @JvmStatic
    fun isVkd3dNone(entry: String): Boolean = nativeIsVkd3dNone(entry)

    @JvmStatic
    fun winePrefixExtractPath(win64: Boolean, path: String): String? = nativeWinePrefixExtractPath(win64, path)

    /** Legacy DXVK builds (< 2.4) install the bundled D8VK DLLs. */
    @JvmStatic
    fun needsD8VK(dxvkEntry: String): Boolean = nativeNeedsD8VK(dxvkEntry)

    @JvmStatic
    fun wined3dRestoreDlls(): Array<String> = nativeWined3dRestoreDlls()

    @JvmStatic
    fun vkd3dNoneRestoreDlls(): Array<String> = nativeVkd3dNoneRestoreDlls()

    @JvmStatic
    fun ddrawNoneRestoreDlls(): Array<String> = nativeDdrawNoneRestoreDlls()

    @JvmStatic
    fun isDdrawNone(ddrawWrapper: String): Boolean = nativeIsDdrawNone(ddrawWrapper)

    @JvmStatic
    fun isCncDdraw(ddrawWrapper: String): Boolean = nativeIsCncDdraw(ddrawWrapper)

    private const val DLL_OVERRIDES = "Software\\Wine\\DllOverrides"
    private const val WINDOW_METRICS = "Control Panel\\Desktop\\WindowMetrics"

    @JvmStatic
    fun createDosdevicesSymlinks(container: Container) {
        val root = requireNotNull(container.rootDir)
        val dosdevices = File(root, ".wine/dosdevices")
        for (file in NativeFileIndex.entries(dosdevices).orEmpty()) {
            if (nativeIsDosDriveName(file.name)) file.delete()
        }

        FileUtils.symlink("../drive_c", File(dosdevices, "c:").path)
        FileUtils.symlink("${root.path}/../..", File(dosdevices, "z:").path)
        for (drive in container.drivesIterator()) {
            val target = File(drive[1])
            val path = target.absolutePath
            if (!target.isDirectory && nativeIsLegacyStoragePath(path)) {
                target.mkdirs()
                FileUtils.chmod(target, 505) // 0771
            }
            val letter = nativeLowerDriveLetter(drive[0])
            FileUtils.symlink(path, File(dosdevices, "$letter:").path)
        }
    }

    private fun setWindowMetrics(editor: WineRegistryEditor) {
        for (row in nativeWindowMetricFonts()) {
            val (name, weight) = row.split('\t')
            editor.setHexValue(WINDOW_METRICS, name, MSLogFont.windowFont(weight.toInt()))
        }
    }

    @JvmStatic
    fun applySystemTweaks(context: Context, wineInfo: WineInfo) {
        val prefix = File(ImageFs.find(context).rootDir, ImageFs.WINEPREFIX)
        WineRegistryEditor(File(prefix, "system.reg")).use { editor ->
            for (row in nativeSystemRegistryTweaks()) {
                val parts = row.split('\t', limit = 3)
                editor.setStringValue(parts[0], parts[1].ifEmpty { null }, parts[2])
            }
        }
        WineRegistryEditor(File(prefix, "user.reg")).use { editor ->
            for (dll in nativeDirect3dOverrideDlls()) editor.setStringValue(DLL_OVERRIDES, dll, "native,builtin")
            for (dll in nativeXinputOverrideDlls()) editor.setStringValue(DLL_OVERRIDES, dll, "builtin,native")
            setWindowMetrics(editor)
            if (nativeShouldOverrideOpenGl32(wineInfo.isArm64EC, GPUInformation.getRenderer(null, null))) {
                editor.setStringValue(DLL_OVERRIDES, "opengl32", "native,builtin")
            }
        }
    }

    @JvmStatic
    fun overrideWinComponentDlls(context: Context, container: Container, identifier: String, useNative: Boolean) {
        try {
            WineRegistryEditor(File(container.rootDir, ".wine/user.reg")).use { editor ->
                val manifest = JSONObject(FileUtils.readString(context, "wincomponents/wincomponents.json"))
                val libraries = manifest.getJSONArray(identifier)
                for (index in 0 until libraries.length()) {
                    val library = libraries.getString(index)
                    val override = nativeWinComponentOverrideValue(useNative)
                    if (override.isNotEmpty()) editor.setStringValue(DLL_OVERRIDES, library, override)
                    else editor.removeValue(DLL_OVERRIDES, library)
                }
            }
        } catch (_: JSONException) {
        }
    }

    @JvmStatic
    @Suppress("UNUSED_PARAMETER")
    fun setWinComponentRegistryKeys(systemRegFile: File, identifier: String, useNative: Boolean, context: Context?) {
        when (nativeWinComponentRegistryKind(identifier)) {
            1 -> WineRegistryEditor(systemRegFile).use { editor ->
                for (key in nativeAudioFilterRegistryKeys()) {
                    if (useNative) {
                        editor.setStringValue(key, "CLSID", nativeAudioFilterClsid())
                        editor.setHexValue(key, "FilterData", nativeAudioFilterData())
                        editor.setStringValue(key, "FriendlyName", "Wave Audio Renderer")
                    } else {
                        editor.removeKey(key)
                    }
                }
            }
            2 -> WineRegistryEditor(systemRegFile).use { editor ->
                val directory = nativeWinComponentAudioDirectory(useNative)
                for (entry in nativeXaudioLibraries()) {
                    val (classId, library) = entry.split('\t')
                    val key = "Software\\Classes\\Wow6432Node\\CLSID\\{$classId}\\InprocServer32"
                    editor.setStringValue(key, null, "C:\\windows\\$directory\\$library")
                }
            }
        }
    }

    @JvmStatic
    fun changeServicesStatus(container: Container, startupSelection: String?) {
        val selection = nativeStartupSelectionValue(startupSelection)
        WineRegistryEditor(File(container.rootDir, ".wine/system.reg")).use { editor ->
            editor.setCreateKeyIfNotExist(false)
            // Service start values come from the WinLite Core Wine prefix rules.
            for (row in nativeServiceStartValues(selection)) {
                val (controlSet, name, value) = row.split('|')
                editor.setDwordValue("System\\$controlSet\\Services\\$name", "Start", value.toInt())
            }
        }
    }

    @JvmStatic
    fun setJoystickRegistryKeys(container: Container, gamepadMode: Int) {
        val key = "Software\\Wine\\DirectInput\\Joysticks"
        val value = GamepadMode.registryValue(gamepadMode)
        WineRegistryEditor(File(container.rootDir, ".wine/user.reg")).use { editor ->
            for (name in nativeJoystickRegistryNames()) {
                if (value == null) editor.removeValue(key, name)
                else editor.setStringValue(key, name, value)
            }
        }
    }

    @JvmStatic private external fun nativeWrapperKey(
        wrapper: String, version: String, vkd3dVersion: String, ddrawWrapper: String
    ): String
    @JvmStatic private external fun nativeUsesDxvk(wrapper: String): Boolean
    @JvmStatic private external fun nativeUsesWined3d(wrapper: String): Boolean
    @JvmStatic private external fun nativeDxvkEntry(version: String): String
    @JvmStatic private external fun nativeVkd3dEntry(version: String): String
    @JvmStatic private external fun nativeIsVkd3dNone(entry: String): Boolean
    @JvmStatic private external fun nativeWinePrefixExtractPath(win64: Boolean, path: String): String?
    @JvmStatic private external fun nativeNeedsD8VK(dxvkEntry: String): Boolean
    @JvmStatic private external fun nativeWined3dRestoreDlls(): Array<String>
    @JvmStatic private external fun nativeVkd3dNoneRestoreDlls(): Array<String>
    @JvmStatic private external fun nativeDdrawNoneRestoreDlls(): Array<String>
    @JvmStatic private external fun nativeIsDdrawNone(ddrawWrapper: String): Boolean
    @JvmStatic private external fun nativeIsCncDdraw(ddrawWrapper: String): Boolean
    @JvmStatic private external fun nativeServiceStartValues(startupSelection: Int): Array<String>
    @JvmStatic private external fun nativeDirect3dOverrideDlls(): Array<String>
    @JvmStatic private external fun nativeXinputOverrideDlls(): Array<String>
    @JvmStatic private external fun nativeShouldOverrideOpenGl32(arm64EC: Boolean, renderer: String): Boolean
    @JvmStatic
    fun winComponentChanges(config: String, previous: String, firstBoot: Boolean): Array<String> =
        nativeWinComponentChanges(config, previous, firstBoot)

    @JvmStatic private external fun nativeWinComponentChanges(
        config: String, previous: String, firstBoot: Boolean
    ): Array<String>
    @JvmStatic private external fun nativeAudioFilterClsid(): String
    @JvmStatic private external fun nativeAudioFilterData(): String
    @JvmStatic private external fun nativeAudioFilterRegistryKeys(): Array<String>
    @JvmStatic private external fun nativeXaudioLibraries(): Array<String>
    @JvmStatic private external fun nativeIsDosDriveName(name: String): Boolean
    @JvmStatic private external fun nativeIsLegacyStoragePath(path: String): Boolean
    @JvmStatic private external fun nativeLowerDriveLetter(letter: String): String
    @JvmStatic private external fun nativeStartupSelectionValue(selection: String?): Int
    @JvmStatic private external fun nativeSystemRegistryTweaks(): Array<String>
    @JvmStatic private external fun nativeWindowMetricFonts(): Array<String>
    @JvmStatic private external fun nativeJoystickRegistryNames(): Array<String>
    @JvmStatic private external fun nativeWinComponentOverrideValue(useNative: Boolean): String
    @JvmStatic private external fun nativeWinComponentRegistryKind(identifier: String): Int
    @JvmStatic private external fun nativeWinComponentAudioDirectory(useNative: Boolean): String
    @JvmStatic private external fun nativeWinComponentDllName(name: String): String
    @JvmStatic private external fun nativeWineBuiltinDllDirectory(arm64EC: Boolean): String

    @JvmStatic
    fun winComponentDllName(catalogName: String): String = nativeWinComponentDllName(catalogName)

    @JvmStatic
    fun wineBuiltinDllDirectory(arm64EC: Boolean): String = nativeWineBuiltinDllDirectory(arm64EC)
}