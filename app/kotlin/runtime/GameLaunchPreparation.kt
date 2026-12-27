package runtime

import input.InputDefaults
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import app.resources.R
import audio.ALSAComponent
import audio.AudioOutputSettings
import audio.PulseAudioComponent
import audio.direct.DirectAudioDriver
import components.ImageFs
import components.content.ContentsManager
import container.AppDefaults
import container.Container
import container.SaveProfiles
import container.SaveRegistry
import container.Shortcut
import graphics.DXVKConfig
import graphics.GuestGraphicsPreparation
import graphics.OpenGLDriverLoader
import graphics.VulkanPacer
import input.xinput.DirectXInput
import input.xinput.DirectXInputSlots
import org.json.JSONException
import runtime.guest.GuestProgramLauncherComponent
import runtime.guest.UnixSocketConfig
import runtime.guest.XEnvironment
import runtime.process.ShortcutCompanionProgram
import runtime.wine.WineInfo
import runtime.wine.WinePrefixPreparation
import runtime.wine.WineRegistryEditor
import runtime.wine.WineUtils
import runtime.x11.NativeX11Component
import runtime.x11.NativeX11View
import runtime.x11.SurfaceFormat
import runtime.x11.SysVSharedMemoryComponent
import runtime.x11.XServer
import steam.SteamLaunch
import storage.FileUtils
import storage.saves.GameSaveManager
import java.io.File
import java.io.IOException
import java.io.UncheckedIOException
import java.util.function.IntConsumer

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
    private val openGlDriver = when (val id = graphics.driver.lowercase()) {
        "freedreno", "gladio" -> id
        else -> "zink"
    }

    @Throws(Failure::class)
    fun prepare(
        server: XServer,
        view: NativeX11View,
        lodBias: Float,
        notify: IntConsumer,
        onGuestExit: Runnable
    ): Prepared {
        val wrapperConfig = DXVKConfig.parseConfig(graphics.wrapperConfig)
        val plan = SessionBridge.prepare(DirectAudioDriver.isSelected(audioDriver))
        val rollback = SessionBridge.rollback()
        var environment: XEnvironment? = null
        var xinput: DirectXInputSlots? = null
        var diagnostics = false
        var companion: String? = null
        var systemVulkan = false
        var launcher: GuestProgramLauncherComponent? = null
        var driver: File? = null
        var prefix: File? = null
        try {
            for (step in plan) {
                when (step) {
                    PreparationStep.SaveProfiles -> try {
                        SaveProfiles.apply(context, container, shortcut)
                    } catch (error: IOException) {
                        throw Failure(context.getString(R.string.ui_save_profile_unavailable), error)
                    } catch (error: UncheckedIOException) {
                        throw Failure(context.getString(R.string.ui_save_profile_unavailable), error)
                    } catch (error: JSONException) {
                        throw Failure(context.getString(R.string.ui_save_profile_unavailable), error)
                    }
                    PreparationStep.WinePrefix -> try {
                        WinePrefixPreparation(context, imageFs, contents, container, shortcut, wine, env)
                            .prepare(graphics.wrapper, wrapperConfig, server.screenInfo, gamepadMode)
                    } catch (error: IOException) {
                        throw Failure(context.getString(R.string.ui_unable_install_system_files), error)
                    } catch (error: UncheckedIOException) {
                        throw Failure(context.getString(R.string.ui_unable_install_system_files), error)
                    } catch (error: JSONException) {
                        throw Failure(context.getString(R.string.ui_unable_install_system_files), error)
                    }
                    PreparationStep.Graphics -> {
                        systemVulkan = GuestGraphicsPreparation(
                            context, imageFs, graphicsConfig, graphics.wrapper, wrapperConfig, env,
                        ).prepare(preferences.getBoolean("use_dri3", true), lodBias, shortcut)
                    }
                    PreparationStep.DirectAudio -> {
                        if (!DirectAudioDriver.install(context, requireNotNull(container.rootDir), wine)) {
                            throw Failure(context.getString(R.string.ui_directaudio_install_failed),
                                IOException("Cannot install DirectAudio for ${wine.identifier()}"))
                        }
                    }
                    PreparationStep.AudioRegistry -> applyAudioRegistry()
                    PreparationStep.DisplayRegistry -> applyDisplayRegistry()
                    PreparationStep.ClearTemporary -> FileUtils.clear(imageFs.tmpDir)
                    PreparationStep.OpenGlDriver -> {
                        driver = try {
                            OpenGLDriverLoader.resolve(context, openGlDriver)
                        } catch (error: IOException) {
                            throw Failure(context.getString(R.string.opengl_driver_launch_failed, openGlDriver), error)
                        }
                    }
                    PreparationStep.LaunchEnvironment -> {
                        val debugChannels = if (preferences.getBoolean("enable_wine_debug", false)) {
                            preferences.getString("wine_debug_channels", AppDefaults.DEFAULT_WINE_DEBUG_CHANNELS)
                        } else null
                        LaunchEnvironment.prepare(
                            env, container, shortcut, option("lc_all", container.lcAll), imageFs.wineprefix,
                            debugChannels, checkNotNull(driver) { "Missing driver for $step" }.absolutePath, "${imageFs.libDir}:/system/lib64",
                            openGlDriver, cpuTopology,
                        )
                        if (openGlDriver == "gladio" && !env.has("GLADIO_X11_SOCKET")) {
                            env.put("GLADIO_X11_SOCKET", imageFs.rootDir.absolutePath + UnixSocketConfig.XSERVER_PATH)
                        }
                    }
                    PreparationStep.CreateEnvironment -> {
                        environment = XEnvironment(context, imageFs)
                    }
                    PreparationStep.SharedMemory -> {
                        checkNotNull(environment) { "Missing environment for $step" }.addComponent(
                            SysVSharedMemoryComponent(socket(UnixSocketConfig.SYSVSHM_SERVER_PATH)),
                            ComponentKind.SharedMemory,
                        )
                    }
                    PreparationStep.NativeX11 -> {
                        val current = checkNotNull(environment) { "Missing environment for $step" }
                        diagnostics = env.get("WINLATOR_X11") == "1"
                        view.setDiagnosticsEnabled(diagnostics, env.get("WINLATOR_X11_CMD_CACHE") != "0")
                        current.addComponent(NativeX11Component(view), ComponentKind.NativeX11)
                        env.put("WINLATOR_NATIVE_X11", "1")
                    }
                    PreparationStep.PrepareAudio -> prepareAudio(checkNotNull(environment) { "Missing environment for $step" }, notify)
                    PreparationStep.SurfaceFormat -> {
                        val surface = server.surfaceFormat
                        env.put("WRAPPER_SURFACE_FORMAT", surface.id)
                        if (surface == SurfaceFormat.RGBA &&
                            (shortcut?.isSurfaceUbwc() ?: container.isSurfaceUbwc())
                        ) {
                            env.put("WRAPPER_AHB_UBWC", "1")
                        }
                    }
                    PreparationStep.GuestLauncher -> {
                        val created = GuestProgramLauncherComponent(
                            contents, wine, container, shortcut, env,
                            server.screenInfo.toString(), systemVulkan,
                        )
                        checkNotNull(environment) { "Missing environment for $step" }.addComponent(created, ComponentKind.GuestLauncher)
                        launcher = created
                    }
                    PreparationStep.Translator -> try {
                        checkNotNull(launcher) { "Missing launcher for $step" }.prepareTranslators()
                    } catch (error: GuestProgramLauncherComponent.TranslatorSetupException) {
                        throw Failure(context.getString(R.string.ui_translator_launch_failed), error)
                    }
                    PreparationStep.SteamLaunch -> SteamLaunch.apply(context, shortcut, env)
                    PreparationStep.VulkanPacer -> {
                        VulkanPacer.configure(context, imageFs, container, shortcut, view, env)
                        checkNotNull(launcher) { "Missing launcher for $step" }.setTerminationCallback { onGuestExit.run() }
                    }
                    PreparationStep.XInput -> {
                        prefix = File(env.get("WINEPREFIX").ifEmpty { imageFs.wineprefix })
                        xinput = DirectXInput.configure(
                            context, prefix, imageFs.tmpDir, wine.isArm64EC,
                            DirectXInput.isEnabled(container, shortcut), gamepadMode, shortcut, env,
                        )
                    }
                    PreparationStep.Companion -> companion = prepareCompanion(checkNotNull(prefix) { "Missing prefix for $step" }, notify)
                }
            }
            return Prepared(checkNotNull(environment), xinput, diagnostics, companion)
        } catch (error: Throwable) {
            for (action in rollback) {
                try {
                    when (action) {
                        RollbackAction.CloseXInput -> xinput?.close()
                        RollbackAction.StopEnvironment -> environment?.stopEnvironmentComponents()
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
        if (kinds.contains(ComponentKind.Alsa.id)) {
            environment.addComponent(ALSAComponent(), ComponentKind.Alsa)
        }
        AudioOutputSettings.apply(env, audioDriver, option(AudioOutputSettings.API, AudioOutputSettings.AUTO),
            option(AudioOutputSettings.BUFFER, ""), option(AudioOutputSettings.LATENCY, ""))
        if (kinds.contains(ComponentKind.PulseAudio.id)) {
            env.put("PULSE_SERVER", imageFs.rootDir.path + UnixSocketConfig.PULSE_SERVER_PATH)
            environment.addComponent(
                PulseAudioComponent(socket(UnixSocketConfig.PULSE_SERVER_PATH), env),
                ComponentKind.PulseAudio,
            )
        } else if (DirectAudioDriver.isSelected(audioDriver)) {
            val requested = DirectAudioDriver.isMicEnabled(option(DirectAudioDriver.EXTRA_MIC, "0"))
            if (DirectAudioDriver.shouldExposeMic(context, requested)) {
                env.put(DirectAudioDriver.ENV_MIC, "1")
            } else if (requested) {
                notify.accept(R.string.ui_directaudio_mic_permission_denied)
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
        WineUtils.applyAudioRegistry(container, audioDriver)
        container.putExtra("audioDriver", audioDriver)
        if (!container.saveSessionData()) {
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
            registry.setStringValue("Software\\Wine\\DirectInput", "MouseWarpOverride",
                InputDefaults.resolve(container::getExtra) { shortcut?.getExtra(it).orEmpty() }.warp)
            val key = "Software\\Wine\\X11 Driver"
            for (name in listOf("EmulateModelist", "EmulateModeset")) {
                if (randr) registry.setStringValue(key, name, "Y") else registry.removeValue(key, name)
            }
            registry.setStringValue(key, "ClientSideWithRender", "N")
        }
    }

    companion object {
        init { System.loadLibrary("guest_runtime") }
        private const val TAG = "GameLaunch"
        private val randrSupport = HashMap<String, Boolean>()

        @JvmStatic private external fun nativeAudioComponentKinds(audioDriver: String): IntArray

        @JvmStatic
        fun saveProgress(context: Context, shortcut: Shortcut?, backup: Boolean) {
            if (!SaveRegistry.finishSession(context)) return
            if (!backup || shortcut == null || !GameSaveManager.isAutoBackupEnabled(shortcut)) return
            val result = GameSaveManager.backup(shortcut, true)
            if (result.ok && result.path == null) Log.i(TAG, "Auto backup unchanged")
            else if (result.ok) Log.i(TAG, "Auto backup completed: ${result.fileCount} files")
            else Log.w(TAG, "Auto backup skipped/failed: ${result.error}")
        }
    }
}
