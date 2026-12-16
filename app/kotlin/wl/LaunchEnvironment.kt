package com.winlator.cmod.core

import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import java.util.function.Supplier

internal object LaunchEnvironment {
    const val AUTOMATIC_MESA_OVERRIDE = "autoMesaGlVersionOverride"

    init {
        System.loadLibrary("winlite_core")
    }

    private class Configuration(container: Container, shortcut: Shortcut?) {
        private val shortcutOwner = shortcut?.takeIf { it.hasOwnEnvVars() }
        val containerEntries = EnvVars(container.envVars).toStringArray()
        val shortcutEntries = shortcutOwner?.let {
            EnvVars(it.getExtra("envVars")).toStringArray()
        }
        val automaticMesa = (shortcutOwner?.getExtra(AUTOMATIC_MESA_OVERRIDE, "0")
            ?: container.getExtra(AUTOMATIC_MESA_OVERRIDE, "0")) == "1"
    }

    data class PreparedGuest(val command: String, val environment: Array<String>)

    data class CpuAffinity(val nativeMask: Short, val wow64Mask: Short, val topology: String)

    @JvmStatic
    fun cpuAffinity(container: Container, shortcut: Shortcut?): CpuAffinity {
        val containerCpus = container.getCPUList(true)
        val containerMask = nativeCpuMask(containerCpus).toShort()
        val wow64Mask = nativeCpuMask(container.getCPUListWoW64(true)).toShort()
        val cpus = shortcut?.getExtra("cpuList", containerCpus) ?: containerCpus
        val sync = shortcut?.getExtra("syncCpuTopology", if (container.isSyncCpuTopology) "1" else "")
            ?.let { it == "1" } ?: container.isSyncCpuTopology
        val mask = if (shortcut == null) containerMask else nativeCpuMask(cpus).toShort()
        return CpuAffinity(mask, if (shortcut == null) wow64Mask else mask, nativeCpuTopology(cpus, sync))
    }

    data class GuestPaths(
        val root: String,
        val home: String,
        val user: String,
        val wineBin: String,
        val box64: String,
        val sharedMemorySocket: String,
        val inputDirectory: String,
        val preloads: Array<String>
    )

    @JvmStatic
    fun configured(container: Container, shortcut: Shortcut?): EnvVars {
        val config = Configuration(container, shortcut)
        val entries = nativeConfigured(config.containerEntries, config.shortcutEntries, config.automaticMesa)
        return EnvVars().apply { replaceEntries(entries) }
    }

    @JvmStatic
    fun prepare(
        target: EnvVars,
        container: Container,
        shortcut: Shortcut?,
        locale: String,
        prefix: String,
        debugChannels: String?,
        driverDirectory: String,
        fallbackLibraryPath: String,
        freedreno: Boolean,
        cpuTopology: String
    ) {
        val config = Configuration(container, shortcut)
        val entries = nativePrepare(
            target.toStringArray(), config.containerEntries, config.shortcutEntries, config.automaticMesa,
            locale, prefix, debugChannels, driverDirectory, fallbackLibraryPath, freedreno, cpuTopology
        )
        target.replaceEntries(entries)
    }

    @JvmStatic
    fun guest(
        configured: EnvVars, boxPreset: EnvVars, fexPreset: EnvVars, paths: GuestPaths,
        arm64: Boolean, emulator32: String, screen: String, shortcut: Shortcut?,
        renderer: String, primaryDns: String?, boxLogs: Boolean, printDebug: Boolean,
        openWithAndroidBrowser: Boolean, shareAndroidClipboard: Boolean,
        systemVulkanFallback: Boolean, ssbs: String?, ssbsPreload: String?,
        pipelineCache: Supplier<String?>
    ): PreparedGuest {
        val result = nativeGuest(
            configured.toStringArray(), boxPreset.toStringArray(), fexPreset.toStringArray(),
            paths.root, paths.home, paths.user, paths.wineBin, paths.box64, paths.sharedMemorySocket,
            paths.inputDirectory, paths.preloads, arm64, emulator32, screen, shortcut?.launchArguments(),
            renderer, primaryDns, boxLogs, printDebug, openWithAndroidBrowser, shareAndroidClipboard,
            systemVulkanFallback, ssbs, ssbsPreload, pipelineCache
        )
        return PreparedGuest(result[0], result.copyOfRange(1, result.size))
    }

    @JvmStatic
    fun clearDriverEnvironment(environment: EnvVars) {
        environment.replaceEntries(nativeClearDriverEnvironment(environment.toStringArray()))
    }

    @JvmStatic
    fun box64Preset(prefix: String, id: String): EnvVars =
        EnvVars().apply { replaceEntries(nativeTranslatorPreset(prefix, id)) }

    @JvmStatic
    fun fexPreset(id: String): EnvVars =
        EnvVars().apply { replaceEntries(nativeTranslatorPreset(null, id)) }

    @JvmStatic external fun splitCommand(command: String): Array<String>
    @JvmStatic external fun isVideoOverrideDisabled(value: String?): Boolean
    @JvmStatic external fun ssbs(supported: Boolean, containerEnabled: Boolean, shortcut: String): String?

    @JvmStatic
    private external fun nativeConfigured(
        container: Array<String>,
        shortcut: Array<String>?,
        automaticMesa: Boolean
    ): Array<String>

    @JvmStatic
    private external fun nativePrepare(
        base: Array<String>,
        container: Array<String>,
        shortcut: Array<String>?,
        automaticMesa: Boolean,
        locale: String,
        prefix: String,
        debugChannels: String?,
        driverDirectory: String,
        fallbackLibraryPath: String,
        freedreno: Boolean,
        cpuTopology: String
    ): Array<String>

    @JvmStatic
    private external fun nativeGuest(
        configured: Array<String>,
        boxPreset: Array<String>,
        fexPreset: Array<String>,
        root: String,
        home: String,
        user: String,
        wineBin: String,
        box64Path: String,
        sharedMemorySocket: String,
        inputDirectory: String,
        preloads: Array<String>,
        arm64: Boolean,
        emulator32: String,
        screen: String,
        shortcutArguments: String?,
        renderer: String,
        primaryDns: String?,
        boxLogs: Boolean,
        printDebug: Boolean,
        openWithAndroidBrowser: Boolean,
        shareAndroidClipboard: Boolean,
        systemVulkanFallback: Boolean,
        ssbs: String?,
        ssbsPreload: String?,
        pipelineCache: Supplier<String?>
    ): Array<String>

    @JvmStatic private external fun nativeClearDriverEnvironment(environment: Array<String>): Array<String>
    @JvmStatic private external fun nativeTranslatorPreset(box64Prefix: String?, id: String): Array<String>
    @JvmStatic private external fun nativeCpuMask(cpus: String?): Int
    @JvmStatic private external fun nativeCpuTopology(cpus: String?, sync: Boolean): String
}
