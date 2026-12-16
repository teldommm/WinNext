package com.winlator.cmod.core

import android.content.Context
import com.winlator.cmod.container.Container
import com.winlator.cmod.winhandler.GamepadMode
import java.io.File
import java.io.IOException
import java.util.Locale

object WineUtils {
    init {
        System.loadLibrary("winlite_core")
    }

    private const val SYSTEM_TWEAKS = 0
    private const val COMPONENT = 1
    private const val SERVICES = 2
    private const val JOYSTICKS = 3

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
        val dosdevices = File(root, ".wine/dosdevices")
        if (!dosdevices.isDirectory && !dosdevices.mkdirs()) return false
        val links = NativeFileIndex.entries(dosdevices) ?: return false
        for (file in links) {
            val name = file.name
            if (name.length == 2 && name[0] in 'a'..'z' && name[1] == ':' && !file.delete()) return false
        }

        if (!FileUtils.symlink("../drive_c", File(dosdevices, "c:").path) ||
            !FileUtils.symlink("${root.path}/../..", File(dosdevices, "z:").path)) return false
        for ((letter, configuredPath) in container.drivesIterator()) {
            val target = File(configuredPath)
            val path = target.absolutePath
            if (!target.isDirectory && path.endsWith("/com.winlator.cmod/storage")) {
                if (!target.mkdirs() && !target.isDirectory) return false
                FileUtils.chmod(target, 505) // 0771
            }
            if (!FileUtils.symlink(path, File(dosdevices, "${letter.lowercase(Locale.ROOT)}:").path)) return false
        }
        return true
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
        val value = GamepadMode.registryValue(gamepadMode).orEmpty()
        applyRegistryPlan(prefix(container), nativeRegistryPlan(JOYSTICKS, 0, value, null))
    }

    private fun prefix(container: Container): File =
        File(container.rootDir ?: throw IOException("Container root is unavailable"), ".wine")

    private fun applyRegistryPlan(prefix: File, plan: Array<Array<String>>) {
        for ((hive, operations) in plan.groupBy { it[0] }) {
            val file = when (hive) {
                "system" -> File(prefix, "system.reg")
                "user" -> File(prefix, "user.reg")
                else -> throw IOException("Unknown Wine registry hive: $hive")
            }
            WineRegistryEditor(file).use { editor ->
                for ((_, operation, key, name, value) in operations) {
                    val entry = name.ifEmpty { null }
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
        }
    }
}
