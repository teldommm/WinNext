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
import com.winlator.cmod.xenvironment.ComponentType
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
        val plan = SessionBridge.prepare(DirectAudioDriver.isSelected(audioDriver))
        val rollback = SessionBridge.rollback()
        var environment: XEnvironment? = null
        var xinput: DirectXInputSlots? = null
        var diagnostics = false
        var companion: String? = null
        var systemVulkan = false
        var launcher: GuestProgramLauncherComponent? = null
        var freedreno = false
        var driver: File? = null
        var prefix: File? = null
        try {
            for (step in plan) {
                when (step) {
                    PREPARATION_SAVE_PROFILES -> try {
                        SaveProfiles.apply(context, container, shortcut)
                    } catch (error: IOException) {
                        throw Failure(context.getString(R.string.ui_unable_install_system_files), error)
                    } catch (error: UncheckedIOException) {
                        throw Failure(context.getString(R.string.ui_unable_install_system_files), error)
                    } catch (error: JSONException) {
                        throw Failure(context.getString(R.string.ui_unable_install_system_files), error)
                    }
                    PREPARATION_WINE_PREFIX -> try {
                        WinePrefixPreparation(context, imageFs, contents, container, shortcut, wine, env)
                            .prepare(graphics.wrapper, wrapperConfig, server.screenInfo, gamepadMode)
                    } catch (error: IOException) {
                        throw Failure(context.getString(R.string.ui_unable_install_system_files), error)
                    } catch (error: UncheckedIOException) {
                        throw Failure(context.getString(R.string.ui_unable_install_system_files), error)
                    } catch (error: JSONException) {
                        throw Failure(context.getString(R.string.ui_unable_install_system_files), error)
                    }
                    PREPARATION_GRAPHICS -> {
                        systemVulkan = GuestGraphicsPreparation(
                            context, imageFs, graphicsConfig, graphics.wrapper, wrapperConfig, env,
                        ).prepare(firstBoot, preferences.getBoolean("use_dri3", true), lodBias, shortcut)
                    }
                    PREPARATION_DIRECT_AUDIO -> {
                        if (!DirectAudioDriver.install(context, imageFs, wine)) {
                            throw Failure(context.getString(R.string.ui_directaudio_install_failed),
                                IOException("Cannot install DirectAudio for ${wine.identifier()}"))
                        }
                    }
                    PREPARATION_AUDIO_REGISTRY -> applyAudioRegistry()
                    PREPARATION_DISPLAY_REGISTRY -> applyDisplayRegistry()
                    PREPARATION_CLEAR_TEMPORARY -> FileUtils.clear(imageFs.tmpDir)
                    PREPARATION_OPENGL_DRIVER -> {
                        freedreno = openGlDriver == "freedreno"
                        driver = try {
                            OpenGLDriverLoader.resolve(context, freedreno)
                        } catch (error: IOException) {
                            throw Failure(context.getString(R.string.opengl_driver_launch_failed, openGlDriver), error)
                        }
                    }
                    PREPARATION_LAUNCH_ENVIRONMENT -> {
                        val debugChannels = if (preferences.getBoolean("enable_wine_debug", false)) {
                            preferences.getString("wine_debug_channels", AppDefaults.DEFAULT_WINE_DEBUG_CHANNELS)
                        } else null
                        LaunchEnvironment.prepare(
                            env, container, shortcut, option("lc_all", container.lcAll), imageFs.wineprefix,
                            debugChannels, driver!!.absolutePath, "${imageFs.libDir}:/system/lib64",
                            freedreno, cpuTopology,
                        )
                    }
                    PREPARATION_CREATE_ENVIRONMENT -> {
                        environment = XEnvironment(context, imageFs)
                    }
                    PREPARATION_SHARED_MEMORY -> {
                        environment!!.addComponent(
                            SysVSharedMemoryComponent(socket(UnixSocketConfig.SYSVSHM_SERVER_PATH)),
                            ComponentType.SHARED_MEMORY,
                        )
                    }
                    PREPARATION_NATIVE_X11 -> {
                        val current = environment!!
                        diagnostics = env.get("WINLATOR_X11") == "1"
                        view.setDiagnosticsEnabled(diagnostics, env.get("WINLATOR_X11_CMD_CACHE") != "0")
                        current.addComponent(NativeX11Component(view), ComponentType.NATIVE_X11)
                        env.put("WINLATOR_NATIVE_X11", "1")
                    }
                    PREPARATION_AUDIO -> prepareAudio(environment!!, notify)
                    PREPARATION_SURFACE_FORMAT -> {
                        val surface = server.surfaceFormat
                        env.put("WRAPPER_SURFACE_FORMAT", surface.id)
                        if (surface == SurfaceFormat.RGBA &&
                            (shortcut?.isSurfaceUbwc() ?: container.isSurfaceUbwc())
                        ) {
                            env.put("WRAPPER_AHB_UBWC", "1")
                        }
                    }
                    PREPARATION_GUEST_LAUNCHER -> {
                        val created = GuestProgramLauncherComponent(
                            contents, wine, container, shortcut, env,
                            server.screenInfo.toString(), systemVulkan,
                        )
                        environment!!.addComponent(created, ComponentType.GUEST_LAUNCHER)
                        launcher = created
                    }
                    PREPARATION_TRANSLATOR -> try {
                        launcher!!.prepareTranslators()
                    } catch (error: GuestProgramLauncherComponent.TranslatorSetupException) {
                        throw Failure(context.getString(R.string.ui_translator_launch_failed), error)
                    }
                    PREPARATION_STEAM_LAUNCH -> SteamLaunch.apply(context, shortcut, env)
                    PREPARATION_VULKAN_PACER -> {
                        VulkanPacer.configure(context, imageFs, container, shortcut, view, env)
                        launcher!!.setTerminationCallback { onGuestExit.run() }
                    }
                    PREPARATION_XINPUT -> {
                        prefix = File(env.get("WINEPREFIX").ifEmpty { imageFs.wineprefix })
                        xinput = DirectXInput.configure(
                            context, prefix!!, imageFs.tmpDir, wine.isArm64EC,
                            DirectXInput.isEnabled(container, shortcut), gamepadMode, shortcut, env,
                        )
                    }
                    PREPARATION_COMPANION -> companion = prepareCompanion(prefix!!, notify)
                }
            }
            return Prepared(checkNotNull(environment), xinput, diagnostics, companion)
        } catch (error: Throwable) {
            for (action in rollback) {
                try {
                    when (action) {
                        ROLLBACK_CLOSE_XINPUT -> xinput?.close()
                        ROLLBACK_STOP_ENVIRONMENT -> environment?.stopEnvironmentComponents()
                    }
                } catch (cleanup: Throwable) {
                    if (error !== cleanup) error.addSuppressed(cleanup)
                }
            }
            throw error
        }
    }

    private fun option(key: String, fallback: String): String {
        val base = container.getExtra(key, null) ?: fallback
        return shortcut?.getExtra(key, base) ?: base
    }

    private fun audioDriver(): String = RuntimeSelection.resolveAudioDriver(
        container.audioDriver,
        shortcut?.getExtra("audioDriver", container.audioDriver) ?: container.audioDriver,
        wine.identifier()
    )

    private fun socket(path: String) = UnixSocketConfig.createSocket(imageFs.rootDir.path, path)

    private fun prepareAudio(environment: XEnvironment, notify: IntConsumer) {
        val kinds = nativeAudioComponentKinds(audioDriver)
        if (kinds.contains(ComponentType.ALSA.id)) {
            environment.addComponent(ALSAComponent(), ComponentType.ALSA)
        }
        AudioOutputSettings.apply(env, audioDriver, option(AudioOutputSettings.API, AudioOutputSettings.AUTO),
            option(AudioOutputSettings.BUFFER, ""), option(AudioOutputSettings.LATENCY, ""))
        if (kinds.contains(ComponentType.PULSE_AUDIO.id)) {
            env.put("PULSE_SERVER", imageFs.rootDir.path + UnixSocketConfig.PULSE_SERVER_PATH)
            environment.addComponent(
                PulseAudioComponent(socket(UnixSocketConfig.PULSE_SERVER_PATH), env),
                ComponentType.PULSE_AUDIO,
            )
        } else if (DirectAudioDriver.isSelected(audioDriver)) {
            val requested = DirectAudioDriver.isMicEnabled(option(DirectAudioDriver.EXTRA_MIC, "0"))
            when (nativeDirectAudioMic(requested, DirectAudioDriver.shouldExposeMic(context, requested))) {
                MIC_EXPOSE -> env.put(DirectAudioDriver.ENV_MIC, "1")
                MIC_PERMISSION_DENIED -> notify.accept(R.string.ui_directaudio_mic_permission_denied)
            }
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
        val previousDriver = container.getExtra("audioDriver", null)
        if (audioDriver == previousDriver) return
        val registryDriver = nativeAudioRegistryDriver(audioDriver)
        if (registryDriver.isNotEmpty()) {
            WineRegistryEditor(File(imageFs.wineprefix, "user.reg")).use {
                it.setStringValue("Software\\Wine\\Drivers", "Audio", registryDriver)
            }
        }
        container.putExtra("audioDriver", audioDriver)
        if (!container.saveData()) {
            container.putExtra("audioDriver", previousDriver)
            throw IOException("Cannot save Wine audio configuration status")
        }
    }

    private fun applyDisplayRegistry() {
        val cacheKey = "${wine.identifier()}@${wine.path}"
        val randr = synchronized(randrSupport) {
            randrSupport.getOrPut(cacheKey) {
                val library = File(wine.path, "lib/wine")
                val arm = File(library, "aarch64-unix/winex11.so")
                val driver = if (arm.isFile) arm else File(library, "x86_64-unix/winex11.so")
                driver.isFile && !FileUtils.fileContainsAny(driver, "XRandR support not compiled in.") &&
                    FileUtils.fileContainsAny(driver, "libXrandr.so", "RRQueryVersion")
            }
        }
        WineRegistryEditor(File(imageFs.wineprefix, "user.reg")).use { registry ->
            val key = "Software\\Wine\\X11 Driver"
            for (name in listOf("EmulateModelist", "EmulateModeset")) {
                if (randr) registry.setStringValue(key, name, "Y") else registry.removeValue(key, name)
            }
            registry.setStringValue(key, "ClientSideWithRender", "N")
        }
    }

    companion object {
        init { System.loadLibrary("winlite_core") }
        private const val TAG = "GameLaunch"
        private const val MIC_EXPOSE = 1
        private const val MIC_PERMISSION_DENIED = 2
        private const val PREPARATION_SAVE_PROFILES = 0
        private const val PREPARATION_WINE_PREFIX = 1
        private const val PREPARATION_GRAPHICS = 2
        private const val PREPARATION_DIRECT_AUDIO = 3
        private const val PREPARATION_AUDIO_REGISTRY = 4
        private const val PREPARATION_DISPLAY_REGISTRY = 5
        private const val PREPARATION_CLEAR_TEMPORARY = 6
        private const val PREPARATION_OPENGL_DRIVER = 7
        private const val PREPARATION_LAUNCH_ENVIRONMENT = 8
        private const val PREPARATION_CREATE_ENVIRONMENT = 9
        private const val PREPARATION_SHARED_MEMORY = 10
        private const val PREPARATION_NATIVE_X11 = 11
        private const val PREPARATION_AUDIO = 12
        private const val PREPARATION_SURFACE_FORMAT = 13
        private const val PREPARATION_GUEST_LAUNCHER = 14
        private const val PREPARATION_TRANSLATOR = 15
        private const val PREPARATION_STEAM_LAUNCH = 16
        private const val PREPARATION_VULKAN_PACER = 17
        private const val PREPARATION_XINPUT = 18
        private const val PREPARATION_COMPANION = 19
        private const val ROLLBACK_CLOSE_XINPUT = 1
        private const val ROLLBACK_STOP_ENVIRONMENT = 2
        private val randrSupport = HashMap<String, Boolean>()

        @JvmStatic private external fun nativeAudioRegistryDriver(audioDriver: String): String
        @JvmStatic private external fun nativeAudioComponentKinds(audioDriver: String): IntArray
        @JvmStatic private external fun nativeDirectAudioMic(requested: Boolean, permitted: Boolean): Int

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
