package com.winlator.cmod.core

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.SaveProfiles
import com.winlator.cmod.container.SaveRegistry
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.contentdialog.DXVKConfig
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.directaudio.DirectAudioDriver
import com.winlator.cmod.inputcontrols.DirectXInputSlots
import com.winlator.cmod.steam.SteamLaunch
import com.winlator.cmod.widget.NativeX11View
import com.winlator.cmod.xconnector.UnixSocketConfig
import com.winlator.cmod.xenvironment.ImageFs
import com.winlator.cmod.xenvironment.XEnvironment
import com.winlator.cmod.xenvironment.components.ALSAComponent
import com.winlator.cmod.xenvironment.components.GuestProgramLauncherComponent
import com.winlator.cmod.xenvironment.components.NativeX11Component
import com.winlator.cmod.xenvironment.components.PulseAudioComponent
import com.winlator.cmod.xenvironment.components.SysVSharedMemoryComponent
import com.winlator.cmod.xserver.SurfaceFormat
import com.winlator.cmod.xserver.XServer
import java.io.File
import java.io.IOException
import java.io.UncheckedIOException
import java.util.function.IntConsumer
import org.json.JSONException

internal class GameLaunchPreparation(
    private val context: Context,
    private val preferences: SharedPreferences,
    private val imageFs: ImageFs,
    private val contents: ContentsManager,
    private val container: Container,
    private val shortcut: Shortcut?,
    private val wine: WineInfo,
    private val graphics: RuntimeSelection.Graphics,
    private val graphicsConfig: HashMap<String, String>,
    private val gamepadMode: Int,
    private val cpuTopology: String
) {
    class Failure(val userMessage: String, cause: Exception) : IOException(userMessage, cause)

    data class Prepared(
        val environment: XEnvironment,
        val xinputSlots: DirectXInputSlots?,
        val diagnosticsEnabled: Boolean,
        val companionCommand: String?
    )

    private val env = EnvVars()
    private val audioDriver = audioDriver()
    private val openGlDriver = if (graphics.driver.equals("freedreno", ignoreCase = true)) "freedreno" else "zink"

    @Throws(Failure::class)
    fun prepare(
        server: XServer,
        view: NativeX11View,
        lodBias: Float,
        notify: IntConsumer,
        onGuestExit: Runnable
    ): Prepared {
        val wrapperConfig = DXVKConfig.parseConfig(graphics.wrapperConfig)
        val firstBoot = container.getExtra("imgVersion").isEmpty()
        try {
            SaveProfiles.apply(context, container, shortcut)
            WinePrefixPreparation(context, imageFs, contents, container, shortcut, wine, env)
                .prepare(graphics.wrapper, wrapperConfig, server.screenInfo, gamepadMode)
        } catch (error: IOException) {
            throw Failure(context.getString(R.string.ui_unable_install_system_files), error)
        } catch (error: UncheckedIOException) {
            throw Failure(context.getString(R.string.ui_unable_install_system_files), error)
        } catch (error: JSONException) {
            throw Failure(context.getString(R.string.ui_unable_install_system_files), error)
        }

        val systemVulkan = GuestGraphicsPreparation(context, imageFs, graphicsConfig, graphics.wrapper, wrapperConfig, env)
            .prepare(firstBoot, preferences.getBoolean("use_dri3", true), lodBias, shortcut)
        if (DirectAudioDriver.isSelected(audioDriver) && !DirectAudioDriver.install(context, imageFs, wine)) {
            notify.accept(R.string.ui_directaudio_install_failed)
        }
        applyAudioRegistry()
        applyDisplayRegistry()

        FileUtils.clear(imageFs.tmpDir)
        val freedreno = openGlDriver == "freedreno"
        val driver = try {
            OpenGLDriverLoader.resolve(context, freedreno)
        } catch (error: IOException) {
            throw Failure(context.getString(R.string.opengl_driver_launch_failed, openGlDriver), error)
        }
        val debugChannels = if (preferences.getBoolean("enable_wine_debug", false)) {
            preferences.getString("wine_debug_channels", AppDefaults.DEFAULT_WINE_DEBUG_CHANNELS)
        } else null
        LaunchEnvironment.prepare(env, container, shortcut, option("lc_all", container.getLC_ALL()), imageFs.wineprefix,
            debugChannels, driver.absolutePath, "${imageFs.libDir}:/system/lib64", freedreno, cpuTopology)

        val environment = XEnvironment(context, imageFs)
        var xinput: DirectXInputSlots? = null
        try {
            environment.addComponent(SysVSharedMemoryComponent(socket(UnixSocketConfig.SYSVSHM_SERVER_PATH)))
            val diagnostics = env.get("WINLATOR_X11") == "1"
            view.setDiagnosticsEnabled(diagnostics, env.get("WINLATOR_X11_CMD_CACHE") != "0")
            environment.addComponent(NativeX11Component(view))
            env.put("WINLATOR_NATIVE_X11", "1")
            prepareAudio(environment, notify)

            val surface = server.surfaceFormat
            env.put("WRAPPER_SURFACE_FORMAT", surface.id)
            if (surface == SurfaceFormat.RGBA && (shortcut?.isSurfaceUbwc ?: container.isSurfaceUbwc)) {
                env.put("WRAPPER_AHB_UBWC", "1")
            }

            val launcher = GuestProgramLauncherComponent(contents, wine, container, shortcut, env,
                server.screenInfo.toString(), systemVulkan)
            environment.addComponent(launcher)
            try {
                launcher.prepareX64Translator()
            } catch (error: GuestProgramLauncherComponent.TranslatorSetupException) {
                throw Failure(context.getString(R.string.ui_translator_launch_failed), error)
            }
            SteamLaunch.apply(context, shortcut, env)
            VulkanPacer.configure(context, imageFs, container, shortcut, view, env)
            launcher.setTerminationCallback { onGuestExit.run() }

            val prefix = File(env.get("WINEPREFIX").ifEmpty { imageFs.wineprefix })
            xinput = DirectXInput.configure(context, prefix, imageFs.tmpDir, wine.isArm64EC,
                DirectXInput.isEnabled(container, shortcut), gamepadMode, shortcut, env)
            val companion = prepareCompanion(prefix, notify)
            return Prepared(environment, xinput, diagnostics, companion)
        } catch (error: Exception) {
            runCatching { xinput?.close() }.exceptionOrNull()?.let(error::addSuppressed)
            runCatching { environment.stopEnvironmentComponents() }.exceptionOrNull()?.let(error::addSuppressed)
            throw error
        }
    }

    private fun option(key: String, fallback: String): String {
        val base = container.getExtra(key, null) ?: fallback
        return shortcut?.getExtra(key, base) ?: base
    }

    private fun audioDriver(): String {
        val selected = Container.resolveAudioDriver(shortcut?.getExtra("audioDriver", container.audioDriver) ?: container.audioDriver)
        if (!DirectAudioDriver.isSelected(selected) || DirectAudioDriver.flavorOf(wine.identifier()) != null) {
            return selected
        }
        return if (DirectAudioDriver.isSelected(container.audioDriver)) Container.DEFAULT_AUDIO_DRIVER else container.audioDriver
    }

    private fun socket(path: String) = UnixSocketConfig.createSocket(imageFs.rootDir.path, path)

    private fun prepareAudio(environment: XEnvironment, notify: IntConsumer) {
        environment.addComponent(ALSAComponent())
        AudioOutputSettings.apply(env, audioDriver, option(AudioOutputSettings.API, AudioOutputSettings.AUTO),
            option(AudioOutputSettings.BUFFER, ""), option(AudioOutputSettings.LATENCY, ""))
        if (audioDriver == Container.AUDIO_PULSE_OBOE) {
            env.put("PULSE_SERVER", imageFs.rootDir.path + UnixSocketConfig.PULSE_SERVER_PATH)
            environment.addComponent(PulseAudioComponent(socket(UnixSocketConfig.PULSE_SERVER_PATH), env))
        } else if (DirectAudioDriver.isSelected(audioDriver)) {
            val requested = DirectAudioDriver.isMicEnabled(option(DirectAudioDriver.EXTRA_MIC, "0"))
            if (DirectAudioDriver.shouldExposeMic(context, requested)) env.put(DirectAudioDriver.ENV_MIC, "1")
            else if (requested) notify.accept(R.string.ui_directaudio_mic_permission_denied)
        }
    }

    private fun prepareCompanion(prefix: File, notify: IntConsumer): String? {
        val path = shortcut?.getExtra(ShortcutCompanionProgram.EXTRA_PATH).orEmpty()
        if (path.isEmpty()) return null
        return try {
            ShortcutCompanionProgram.stage(container, File(prefix, "drive_c"), path, env)
        } catch (error: IOException) {
            Log.w(TAG, "Could not start companion executable", error)
            notify.accept(R.string.ui_companion_executable_failed)
            null
        }
    }

    private fun applyAudioRegistry() {
        if (audioDriver == container.getExtra("audioDriver")) return
        val registryDriver = when {
            audioDriver == Container.AUDIO_ALSA_OBOE -> "alsa"
            audioDriver == Container.AUDIO_PULSE_OBOE -> "pulse"
            DirectAudioDriver.isSelected(audioDriver) -> DirectAudioDriver.IDENTIFIER
            else -> null
        }
        if (registryDriver != null) {
            WineRegistryEditor(File(imageFs.wineprefix, "user.reg")).use {
                it.setStringValue("Software\\Wine\\Drivers", "Audio", registryDriver)
            }
        }
        container.putExtra("audioDriver", audioDriver)
        container.saveData()
    }

    private fun applyDisplayRegistry() {
        val cacheKey = "${wine.identifier()}@${wine.path}"
        val randr = synchronized(randrSupport) {
            randrSupport.getOrPut(cacheKey) {
                val arm = File(wine.path, "lib/wine/aarch64-unix/winex11.so")
                val driver = if (arm.isFile) arm else File(wine.path, "lib/wine/x86_64-unix/winex11.so")
                driver.isFile && FileUtils.fileContainsAny(driver, "libXrandr.so", "RRQueryVersion") &&
                    !FileUtils.fileContainsAny(driver, "XRandR support not compiled in.")
            }
        }
        WineRegistryEditor(File(imageFs.wineprefix, "user.reg")).use { registry ->
            val key = "Software\\Wine\\X11 Driver"
            for (value in listOf("EmulateModelist", "EmulateModeset")) {
                if (randr) registry.setStringValue(key, value, "Y") else registry.removeValue(key, value)
            }
            registry.setStringValue(key, "ClientSideWithRender", "N")
        }
    }

    companion object {
        private const val TAG = "GameLaunch"
        private val randrSupport = HashMap<String, Boolean>()

        @JvmStatic
        fun saveProgress(context: Context, shortcut: Shortcut?, backup: Boolean) {
            SaveRegistry.finishSession(context)
            if (!backup || shortcut == null || !GameSaveManager.shouldAutoBackup(shortcut)) return
            val result = GameSaveManager.backup(shortcut, true)
            if (result.ok) Log.i(TAG, "Auto backup completed: ${result.fileCount} files")
            else Log.w(TAG, "Auto backup skipped/failed: ${result.error}")
        }
    }
}
