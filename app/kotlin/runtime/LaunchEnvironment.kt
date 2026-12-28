package runtime

import container.Container
import container.Shortcut
import runtime.cpu.CpuAffinity
import java.util.function.Supplier

internal object LaunchEnvironment {
    const val AUTOMATIC_MESA_OVERRIDE = "autoMesaGlVersionOverride"

    init {
        System.loadLibrary("guest_runtime")
    }

    private class Configuration(container: Container, shortcut: Shortcut?) {
        val containerEntries = EnvVars(container.envVars).toStringArray()
        private val overrides = LaunchOverrides.Environment(
            shortcut?.getExtra("envVars", null), shortcut?.getExtra("removedEnvVars", null)
        )
        val automaticMesa = container.getExtra(AUTOMATIC_MESA_OVERRIDE, "0") == "1" &&
            !EnvVars(overrides.values).has("MESA_GL_VERSION_OVERRIDE")
        val shortcutEntries = if (overrides.values == null && overrides.removed == null) null
            else overrides.resolve(EnvVars(container.envVars)).toStringArray()
    }

    data class PreparedGuest(val command: String, val environment: Array<String>)

    @JvmStatic
    fun cpuAffinity(container: Container, shortcut: Shortcut?): CpuAffinity {
        val containerCpus = container.getCPUList(true)
        val cpus = shortcut?.getExtra("cpuList", containerCpus) ?: containerCpus
        val sync = shortcut?.getExtra("syncCpuTopology", if (container.isSyncCpuTopology) "1" else "")
            ?.let { it == "1" } ?: container.isSyncCpuTopology
        val count = Runtime.getRuntime().availableProcessors().coerceIn(1, Int.SIZE_BITS)
        // Keep the mapping valid for Wine even when settings came from a different device.
        fun normalize(list: String?) = list.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 0 until count }.distinct().joinToString(",")
        val selected = normalize(cpus)
        val mask = nativeCpuMask(selected)
        val wow64Mask = if (shortcut == null) nativeCpuMask(normalize(container.getCPUListWoW64(true))) else mask
        return CpuAffinity(mask, wow64Mask, nativeCpuTopology(selected, sync), count)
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
        openGlDriver: String,
        cpuTopology: String
    ) {
        val config = Configuration(container, shortcut)
        val entries = nativePrepare(
            target.toStringArray(), config.containerEntries, config.shortcutEntries, config.automaticMesa,
            locale, prefix, debugChannels, driverDirectory, fallbackLibraryPath, openGlDriver, cpuTopology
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
        openGlDriver: String,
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

    @JvmStatic private external fun nativeTranslatorPreset(box64Prefix: String?, id: String): Array<String>
    @JvmStatic private external fun nativeCpuMask(cpus: String?): Int
    @JvmStatic private external fun nativeCpuTopology(cpus: String?, sync: Boolean): String
}
