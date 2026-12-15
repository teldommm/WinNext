package com.winlator.cmod.core

import android.content.Context
import com.winlator.cmod.container.Container
import com.winlator.cmod.winhandler.GamepadMode
import com.winlator.cmod.xenvironment.ImageFs
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.util.Locale

object WineUtils {
    private const val DLL_OVERRIDES = "Software\\Wine\\DllOverrides"
    private const val WINDOW_METRICS = "Control Panel\\Desktop\\WindowMetrics"
    private const val AUDIO_FILTER = "{E30629D1-27E5-11CE-875D-00608CB78066}"
    private const val AUDIO_FILTER_INSTANCE = "CLSID\\{083863F1-70DE-11D0-BD40-00A0C911CE86}\\Instance\\$AUDIO_FILTER"
    private const val AUDIO_FILTER_DATA = "02000000000080000100000000000000307069330200000000000000010000000000000000000000307479330000000038000000480000006175647300001000800000aa00389b710100000000001000800000aa00389b71"

    private val driveName = Regex("[a-z]:")
    private val direct3d = listOf("d3d8", "d3d9", "d3d10", "d3d10_1", "d3d10core", "d3d11", "d3d12", "d3d12core", "ddraw", "dxgi", "wined3d")
    private val xinput = listOf("dinput", "dinput8", "xinput1_1", "xinput1_2", "xinput1_3", "xinput1_4", "xinput9_1_0", "xinputuap")

    @JvmStatic
    fun createDosdevicesSymlinks(container: Container) {
        val root = requireNotNull(container.rootDir)
        val dosdevices = File(root, ".wine/dosdevices")
        for (file in NativeFileIndex.entries(dosdevices).orEmpty()) {
            if (driveName.matches(file.name)) file.delete()
        }

        FileUtils.symlink("../drive_c", File(dosdevices, "c:").path)
        FileUtils.symlink("${root.path}/../..", File(dosdevices, "z:").path)
        for (drive in container.drivesIterator()) {
            val target = File(drive[1])
            val path = target.absolutePath
            if (!target.isDirectory && path.endsWith("/com.winlator.cmod/storage")) {
                target.mkdirs()
                FileUtils.chmod(target, 505) // 0771
            }
            val letter = drive[0].lowercase(Locale.ENGLISH)
            FileUtils.symlink(path, File(dosdevices, "$letter:").path)
        }
    }

    private fun setWindowMetrics(editor: WineRegistryEditor) {
        val normal = MSLogFont.windowFont(400)
        val bold = MSLogFont.windowFont(700)
        editor.setHexValue(WINDOW_METRICS, "CaptionFont", bold)
        editor.setHexValue(WINDOW_METRICS, "IconFont", normal)
        editor.setHexValue(WINDOW_METRICS, "MenuFont", normal)
        editor.setHexValue(WINDOW_METRICS, "MessageFont", normal)
        editor.setHexValue(WINDOW_METRICS, "SmCaptionFont", normal)
        editor.setHexValue(WINDOW_METRICS, "StatusFont", normal)
    }

    @JvmStatic
    fun applySystemTweaks(context: Context, wineInfo: WineInfo) {
        val prefix = File(ImageFs.find(context).rootDir, ImageFs.WINEPREFIX)
        WineRegistryEditor(File(prefix, "system.reg")).use { editor ->
            editor.setStringValue("Software\\Classes\\.reg", null, "REGfile")
            editor.setStringValue("Software\\Classes\\.reg", "Content Type", "application/reg")
            editor.setStringValue("Software\\Classes\\REGfile\\Shell\\Open\\command", null, "C:\\windows\\regedit.exe /C \"%1\"")
            editor.setStringValue("Software\\Classes\\dllfile\\DefaultIcon", null, "shell32.dll,-154")
            editor.setStringValue("Software\\Classes\\lnkfile\\DefaultIcon", null, "shell32.dll,-30")
            editor.setStringValue("Software\\Classes\\inifile\\DefaultIcon", null, "shell32.dll,-151")
        }
        WineRegistryEditor(File(prefix, "user.reg")).use { editor ->
            direct3d.forEach { editor.setStringValue(DLL_OVERRIDES, it, "native,builtin") }
            xinput.forEach { editor.setStringValue(DLL_OVERRIDES, it, "builtin,native") }
            setWindowMetrics(editor)
            if (wineInfo.isArm64EC && !GPUInformation.getRenderer(null, null).contains("Mali")) {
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
                    if (useNative) editor.setStringValue(DLL_OVERRIDES, library, "native,builtin")
                    else editor.removeValue(DLL_OVERRIDES, library)
                }
            }
        } catch (_: JSONException) {
        }
    }

    @JvmStatic
    @Suppress("UNUSED_PARAMETER")
    fun setWinComponentRegistryKeys(systemRegFile: File, identifier: String, useNative: Boolean, context: Context?) {
        when (identifier) {
            "directsound" -> WineRegistryEditor(systemRegFile).use { editor ->
                val keys = listOf(
                    "Software\\Classes\\Wow6432Node\\$AUDIO_FILTER_INSTANCE",
                    "Software\\Classes\\$AUDIO_FILTER_INSTANCE",
                )
                for (key in keys) {
                    if (useNative) {
                        editor.setStringValue(key, "CLSID", AUDIO_FILTER)
                        editor.setHexValue(key, "FilterData", AUDIO_FILTER_DATA)
                        editor.setStringValue(key, "FriendlyName", "Wave Audio Renderer")
                    } else {
                        editor.removeKey(key)
                    }
                }
            }
            "xaudio" -> WineRegistryEditor(systemRegFile).use { editor ->
                val directory = if (useNative) "syswow64" else "system32"
                for ((classId, library) in audioLibraries) {
                    val key = "Software\\Classes\\Wow6432Node\\CLSID\\{$classId}\\InprocServer32"
                    editor.setStringValue(key, null, "C:\\windows\\$directory\\$library")
                }
            }
        }
    }

    @JvmStatic
    fun changeServicesStatus(container: Container, startupSelection: String?) {
        val selection = startupSelection?.toByteOrNull() ?: Container.STARTUP_SELECTION_NORMAL
        val aggressive = selection == Container.STARTUP_SELECTION_AGGRESSIVE
        val essential = selection == Container.STARTUP_SELECTION_ESSENTIAL
        WineRegistryEditor(File(container.rootDir, ".wine/system.reg")).use { editor ->
            editor.setCreateKeyIfNotExist(false)
            // Write all defaults on every switch, including services managed only by Aggressive.
            for ((service, defaultValue) in serviceDefaults) {
                val name = if (service == "NDIS") "Ndis" else service
                val value = when {
                    service == "NDIS" -> if (essential || aggressive) 4 else 2
                    aggressive && service == "MountMgr" -> 2
                    (aggressive || (essential && service in baseServices)) ->
                        if (service in essentialDeviceServices) 2 else 4
                    else -> defaultValue
                }
                for (controlSet in controlSets) {
                    editor.setDwordValue("System\\$controlSet\\Services\\$name", "Start", value)
                }
            }
        }
    }

    @JvmStatic
    fun setJoystickRegistryKeys(container: Container, gamepadMode: Int) {
        val key = "Software\\Wine\\DirectInput\\Joysticks"
        val value = GamepadMode.registryValue(gamepadMode)
        WineRegistryEditor(File(container.rootDir, ".wine/user.reg")).use { editor ->
            for (slot in 0 until 4) {
                for (name in listOf("Generic HID Gamepad $slot", "ric HID Gamepad $slot")) {
                    if (value == null) editor.removeValue(key, name)
                    else editor.setStringValue(key, name, value)
                }
            }
        }
    }

    private val essentialDeviceServices = setOf("winebus", "winehid", "PlugPlay")
    private val controlSets = listOf("CurrentControlSet", "ControlSet001", "ControlSet002")
    private val baseServices = setOf(
        "BITS", "Eventlog", "HTTP", "LanmanServer", "NDIS",
        "PlugPlay", "RpcSs", "scardsvr", "Schedule", "Spooler",
        "StiSvc", "TermService", "winebus", "winehid", "Winmgmt",
        "wuauserv",
    )
    private val serviceDefaults = mapOf(
        "BITS" to 3, "Eventlog" to 2, "FontCache" to 3, "FontCache3.0.0.0" to 3,
        "HTTP" to 3, "LanmanServer" to 3, "MountMgr" to 2, "MSIServer" to 3,
        "NDIS" to 2, "nsiproxy" to 3, "PlugPlay" to 4, "RpcSs" to 4,
        "scardsvr" to 3, "Schedule" to 3, "SharedGpuResources" to 2, "Spooler" to 3,
        "StiSvc" to 3, "TermService" to 3, "TrkWks" to 3, "W32Time" to 3,
        "Winmgmt" to 3, "wuauserv" to 3, "winebus" to 2, "winehid" to 2,
    )

    private val audioLibraries = listOf(
        "074B110F-7F58-4743-AEA5-12F1B5074ED" to "xactengine3_5.dll",
        "0977D092-2D95-4E43-8D42-9DDCC2545ED5" to "xactengine3_4.dll",
        "0AA000AA-F404-11D9-BD7A-0010DC4F8F81" to "xactengine2_0.dll",
        "1138472B-D187-44E9-81F2-AE1B0E7785F1" to "xactengine2_3.dll",
        "1F1B577E-5E5A-4E8A-BA73-C657EA8E8598" to "xactengine2_1.dll",
        "248D8A3B-6256-44D3-A018-2AC96C459F47" to "xactengine3_6.dll",
        "343E68E6-8F82-4A8D-A2DA-6E9A944B378C" to "xactengine2_9.dll",
        "3A2495CE-31D0-435B-8CCF-E9F0843FD960" to "xactengine2_6.dll",
        "3B80EE2A-B0F5-4780-9E30-90CB39685B03" to "xactengine3_0.dll",
        "54B68BC7-3A45-416B-A8C9-19BF19EC1DF5" to "xactengine2_5.dll",
        "65D822A4-4799-42C6-9B18-D26CF66DD320" to "xactengine2_10.dll",
        "77C56BF4-18A1-42B0-88AF-5072CE814949" to "xactengine2_8.dll",
        "94C1AFFA-66E7-4961-9521-CFDEF3128D4F" to "xactengine3_3.dll",
        "962F5027-99BE-4692-A468-85802CF8DE61" to "xactengine3_1.dll",
        "BC3E0FC6-2E0D-4C45-BC61-D9C328319BD8" to "xactengine2_4.dll",
        "BCC782BC-6492-4C22-8C35-F5D72FE73C6E" to "xactengine3_7.dll",
        "C60FAE90-4183-4A3F-B2F7-AC1DC49B0E5C" to "xactengine2_2.dll",
        "CD0D66EC-8057-43F5-ACBD-66DFB36FD78C" to "xactengine2_7.dll",
        "D3332F02-3DD0-4DE9-9AEC-20D85C4111B6" to "xactengine3_2.dll",
        "03219E78-5BC3-44D1-B92E-F63D89CC6526" to "xaudio2_4.dll",
        "2139E6DA-C341-4774-9AC3-B4E026347F64" to "xaudio2_5.dll",
        "3EDA9B49-2085-498B-9BB2-39A6778493DE" to "xaudio2_6.dll",
        "4C5E637A-16C7-4DE3-9C46-5ED22181962D" to "xaudio2_3.dll",
        "4C9B6DDE-6809-46E6-A278-9B6A97588670" to "xaudio2_5.dll",
        "5A508685-A254-4FBA-9B82-9A24B00306AF" to "xaudio2_7.dll",
        "629CF0DE-3ECC-41E7-9926-F7E43EEBEC51" to "xaudio2_2.dll",
        "6A93130E-1D53-41D1-A9CF-E758800BB179" to "xaudio2_7.dll",
        "8BB7778B-645B-4475-9A73-1DE3170BD3AF" to "xaudio2_4.dll",
        "9CAB402C-1D37-44B4-886D-FA4F36170A4C" to "xaudio2_3.dll",
        "B802058A-464A-42DB-BC10-B650D6F2586A" to "xaudio2_2.dll",
        "C1E3F122-A2EA-442C-854F-20D98F8357A1" to "xaudio2_1.dll",
        "C7338B95-52B8-4542-AA79-42EB016C8C1C" to "xaudio2_4.dll",
        "CAC1105F-619B-4D04-831A-44E1CBF12D57" to "xaudio2_7.dll",
        "CECEC95A-D894-491A-BEE3-5E106FB59F2D" to "xaudio2_6.dll",
        "D06DF0D0-8518-441E-822F-5451D5C595B8" to "xaudio2_5.dll",
        "E180344B-AC83-4483-959E-18A5C56A5E19" to "xaudio2_3.dll",
        "E21A7345-EB21-468E-BE50-804DB97CF708" to "xaudio2_1.dll",
        "E48C5A3F-93EF-43BB-A092-2C7CEB946F27" to "xaudio2_6.dll",
        "F4769300-B949-4DF9-B333-00D33932E9A6" to "xaudio2_1.dll",
        "F5CA7B34-8055-42C0-B836-216129EB7E30" to "xaudio2_2.dll",
    )
}
