package com.winlator.cmod.core

import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut

internal object LaunchEnvironment {
    const val AUTOMATIC_MESA_OVERRIDE = "autoMesaGlVersionOverride"

    init {
        System.loadLibrary("ludashix11")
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
        target: EnvVars, wineBin: String, box64Path: String, arm64: Boolean,
        emulator32: String, screen: String, shortcut: Shortcut?
    ): PreparedGuest {
        val result = nativeGuest(target.toStringArray(), wineBin, box64Path, arm64,
            emulator32, screen, shortcut?.launchArguments())
        return PreparedGuest(result[0], result.copyOfRange(1, result.size))
    }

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
        base: Array<String>,
        wineBin: String,
        box64Path: String,
        arm64: Boolean,
        emulator32: String,
        screen: String,
        shortcutArguments: String?
    ): Array<String>
}
