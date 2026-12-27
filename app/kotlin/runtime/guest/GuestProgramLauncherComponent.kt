package runtime.guest

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import androidx.preference.PreferenceManager
import components.ImageFs
import components.content.ContentProfile.ContentType
import components.content.ContentsManager
import container.Container
import container.Shortcut
import graphics.GPUInformation
import platform.Callback
import runtime.EnvVars
import runtime.LaunchEnvironment
import runtime.RuntimeSelection
import runtime.TranslatorPresets
import runtime.cpu.ForceSsbs
import runtime.process.ProcessHelper
import runtime.wine.WineInfo
import runtime.wine.WineRegistryEditor
import storage.FileUtils
import storage.TarCompressorUtils
import java.io.File
import java.io.IOException
import java.io.UncheckedIOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

class GuestProgramLauncherComponent(
    private val contentsManager: ContentsManager,
    private val wineInfo: WineInfo,
    private val container: Container,
    private val shortcut: Shortcut?,
    private val envVars: EnvVars,
    private val screen: String,
    private val systemVulkanFallback: Boolean,
) : EnvironmentComponent() {
    private val translators = RuntimeSelection.translators(wineInfo.isArm64EC, container, shortcut)
    @Volatile private var terminationCallback: Callback<Int>? = null
    private var ownedLaunchId: Long? = null

    override fun start() {
        synchronized(launchLock) {
            val id = ++launchId
            ownedLaunchId = id
            pid = execGuestProgram(id)
        }
    }

    override fun stop() {
        synchronized(launchLock) {
            if (ownedLaunchId == launchId && pid != -1) {
                ProcessHelper.killLauncher(pid)
                pid = -1
            }
        }
    }

    fun setTerminationCallback(callback: Callback<Int>?) {
        terminationCallback = callback
    }

    private fun applyRuntimeContent(
        type: ContentType,
        version: String,
        bundledAsset: String,
        destination: File,
    ): Boolean {
        val installed = RuntimeSelection.installedTranslator(contentsManager, type, version)
        if (installed != null) return contentsManager.applyContent(installed)
        if (type != ContentType.CONTENT_TYPE_FEXCORE) {
            return TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, environment.context, bundledAsset, destination)
        }
        // Both destinations must be inside the native extractor's root.
        val root = environment.imageFs.rootDir
        return TarCompressorUtils.extract(
            TarCompressorUtils.Type.ZSTD, environment.context, bundledAsset, root, BundledFex.layout(root, destination),
        )
    }

    private fun fexcoreUnixLibDir(): File = File(environment.imageFs.rootDir, BundledFex.UNIX_LIB_DIR)

    private fun prepareTranslatorFiles(prefix: File) {
        val root = environment.imageFs.rootDir
        val arm64 = wineInfo.isArm64EC
        val system32 = File(prefix, "drive_c/windows/system32")
        val boxVersion = translators.boxVersion
        val fexVersion = translators.fexVersion
        val boxMarker = File(root, "usr/bin/.winlite-box64-version")
        val fexMarker = File(fexcoreUnixLibDir(), ".winlite-fexcore-version")
        val boxFile = if (arm64) File(system32, "wowbox64.dll") else File(root, "usr/bin/box64")
        val pending = File(prefix, ".winlite-translators-pending")
        val recovering = pending.exists()
        val fexProfile = if (arm64) {
            RuntimeSelection.installedTranslator(contentsManager, ContentType.CONTENT_TYPE_FEXCORE, fexVersion)
        } else null
        fun fexDllsPresent() = listOf("libarm64ecfex.dll", "libwow64fex.dll").all { File(system32, it).isFile }
        fun fexUnixPresent() = listOf("libarm64ecfex.so", "libwow64fex.so").all {
            File(fexcoreUnixLibDir(), it).isFile
        }
        val fexPrefixReady = if (fexProfile == null) fexDllsPresent() else contentsManager.isContentApplied(fexProfile)
        val bundledUnix = fexProfile == null && fexVersion.endsWith("-unix")
        val fexUnixReady = if (fexProfile == null) {
            !bundledUnix || (fexUnixPresent() && FileUtils.readString(fexMarker) == fexVersion)
        } else {
            container.getExtra("fexcoreUnixLibs") != "1" || fexUnixPresent()
        }

        val actions = nativeTranslatorInstallPlan(
            arm64, if (arm64) container.getExtra("box64Version") else FileUtils.readString(boxMarker),
            boxVersion, boxFile.isFile && !recovering, container.getExtra("fexcoreVersion"), fexVersion,
            fexPrefixReady && !recovering, fexUnixReady,
        )
        if (actions != 0 && !FileUtils.writeString(pending, "preparing")) {
            throw IOException("Cannot record translator preparation")
        }
        val updates = linkedMapOf<String, String>()
        if (actions and INSTALL_BOX != 0) {
            if (!arm64 && boxMarker.exists() && !FileUtils.delete(boxMarker)) {
                throw IOException("Cannot clear Box64 installation status")
            }
            val installed = if (arm64) {
                applyRuntimeContent(ContentType.CONTENT_TYPE_WOWBOX64, boxVersion,
                    "wowbox64/wowbox64-$boxVersion.tzst", system32)
            } else {
                applyRuntimeContent(ContentType.CONTENT_TYPE_BOX64, boxVersion, "box64/box64-$boxVersion.tzst", root)
            }
            if (!installed || !boxFile.isFile) throw IOException("Cannot install Box64 version $boxVersion")
            if (!arm64) {
                makeBox64Executable(root)
                if (!boxFile.canExecute() || !FileUtils.writeString(boxMarker, boxVersion)) {
                    throw IOException("Cannot finish installing Box64 version $boxVersion")
                }
            }
            updates["box64Version"] = boxVersion
        }
        if (actions and INSTALL_FEX != 0) {
            if ((bundledUnix || fexProfile != null) && fexMarker.exists() && !FileUtils.delete(fexMarker)) {
                throw IOException("Cannot clear FEXCore installation status")
            }
            val installed = if (fexProfile == null) {
                applyRuntimeContent(ContentType.CONTENT_TYPE_FEXCORE, fexVersion,
                    "fexcore/fexcore-$fexVersion.tzst", system32) && fexDllsPresent() &&
                    (!bundledUnix || (fexUnixPresent() && FileUtils.writeString(fexMarker, fexVersion)))
            } else {
                contentsManager.applyContent(fexProfile) && contentsManager.isContentApplied(fexProfile)
            }
            if (!installed) throw IOException("Cannot install FEXCore version $fexVersion")
            updates["fexcoreVersion"] = fexVersion
            val usesUnix = if (fexProfile == null) bundledUnix else fexUnixPresent()
            updates["fexcoreUnixLibs"] = if (usesUnix) "1" else "0"
        }
        if (arm64) {
            if (usesCross86) installCross86(system32)
            configureX64Translator(prefix)
        }
        if (updates.isNotEmpty()) {
            val previous = updates.keys.associateWith { container.getExtra(it, null) }
            updates.forEach(container::putExtra)
            if (!container.saveSessionData()) {
                previous.forEach(container::putExtra)
                throw IOException("Cannot save translator installation status")
            }
        }
        if (pending.exists() && !FileUtils.delete(pending)) {
            throw IOException("Cannot clear translator preparation status")
        }
    }

    class TranslatorSetupException internal constructor(cause: IOException) : IOException(cause.message, cause)

    @Throws(TranslatorSetupException::class)
    fun prepareTranslators() {
        val prefix = File(envVars["WINEPREFIX"].ifEmpty { environment.imageFs.wineprefix })
        try {
            val home = container.rootDir ?: throw IOException("Missing container home")
            prepareTranslatorFiles(BundledFex.physicalPrefix(environment.imageFs.rootDir, home, prefix))
        } catch (error: IOException) {
            throw TranslatorSetupException(error)
        } catch (error: UncheckedIOException) {
            throw TranslatorSetupException(error.cause ?: IOException(error))
        }
    }

    private fun configureX64Translator(prefix: File) {
        val cross86 = translators.emulator64 == Container.EMULATOR_CROSS86
        val systemReg = File(prefix, "system.reg")
        if (!systemReg.isFile) {
            if (usesCross86) throw IOException("cross86 requires an initialized Wine prefix: $prefix")
            return
        }

        var changed = false
        val selected = WineRegistryEditor(systemReg).use { registry ->
            val current = registry.getStringValue(ARM64EC_TRANSLATOR_KEY, null).orEmpty()
            val choice = RuntimeSelection.selectX64Translator(
                cross86, translators.explicitEmulator64, current
            )
            if (!choice.second) current
            else {
                registry.setStringValue(ARM64EC_TRANSLATOR_KEY, null, choice.first)
                changed = true
                choice.first
            }
        }

        if (changed) {
            WineRegistryEditor(systemReg).use { registry ->
                val saved = registry.getStringValue(ARM64EC_TRANSLATOR_KEY, null).orEmpty()
                if (!saved.equals(selected, ignoreCase = true)) {
                    throw IOException("Wine registry did not retain the 64-bit translator $selected: $systemReg")
                }
            }
        }
        Log.i(TAG, "Configured x86-64 translator: $selected")
    }

    private val usesCross86: Boolean
        get() = translators.emulator32 == Container.EMULATOR_CROSS86 ||
            translators.emulator64 == Container.EMULATOR_CROSS86

    private fun installCross86(system32: File) {
        val asset = "cross86/cross86.tzst"
        val digest = MessageDigest.getInstance("SHA-256")
        environment.context.assets.open(asset).use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val version = digest.digest().joinToString("") { "%02x".format(it) }
        val marker = File(system32, ".winlite-cross86-version")
        val names = listOf("cross86-arm64ec.dll", "cross86-wow64.dll", "cross86-cache-service.exe")
        if (FileUtils.readString(marker) == version && names.all { File(system32, it).length() > 0 }) return
        val stage = Files.createTempDirectory(system32.toPath(), "cross86-").toFile()
        try {
            val extracted = TarCompressorUtils.extractRegularAsset(
                TarCompressorUtils.Type.ZSTD, environment.context, asset, stage,
            )
            if (!extracted || names.any { File(stage, it).length() == 0L }) {
                throw IOException("Incomplete cross86 package: $asset")
            }
            Files.deleteIfExists(marker.toPath())
            for (name in names) {
                Files.move(File(stage, name).toPath(), File(system32, name).toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            }
            if (!FileUtils.writeString(marker, version)) throw IOException("Cannot record cross86 version")
        } finally {
            stage.deleteRecursively()
        }
    }

    private fun execGuestProgram(id: Long): Int {
        val context = environment.context
        val imageFs = environment.imageFs
        val root = imageFs.rootDir
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        val nativeLibs = File(context.applicationInfo.nativeLibraryDir)
        val guestLibs = imageFs.libDir
        val fakeInput = installFakeInput(nativeLibs, guestLibs)
        val preloads = nativePreloadList(guestLibs.path, fakeInput.absolutePath)

        val input = File(root, "dev/input").apply { mkdirs() }
        val arm64 = wineInfo.isArm64EC
        val ssbs = LaunchEnvironment.ssbs(
            arm64 && ForceSsbs.isSupportedWine(wineInfo.identifier()),
            container.isForceSsbs,
            shortcut?.getExtra("forceSsbs").orEmpty(),
        )
        val ssbsPreload = if (ssbs == "1") installSsbsPreload(imageFs, nativeLibs) else null
        val paths = LaunchEnvironment.GuestPaths(
            root.path, imageFs.home_path, ImageFs.USER, "${imageFs.winePath}/bin", "${imageFs.binDir}/box64",
            root.path + UnixSocketConfig.SYSVSHM_SERVER_PATH, input.absolutePath, preloads,
        )
        val configured = if (arm64 && usesCross86) {
            TranslatorPresets.CROSS86.environment(context, translators.crossPreset).apply { putAll(envVars) }
        } else envVars
        val guest = LaunchEnvironment.guest(
            configured,
            TranslatorPresets.BOX64.environment(context, translators.boxPreset),
            TranslatorPresets.FEXCORE.environment(context, translators.fexPreset),
            paths,
            arm64,
            translators.emulator32,
            screen,
            shortcut,
            GPUInformation.getRenderer(null, null),
            primaryDns(context),
            preferences.getBoolean("enable_box64_logs", false),
            ProcessHelper.PRINT_DEBUG,
            preferences.getBoolean("open_with_android_browser", false),
            preferences.getBoolean("share_android_clipboard", false),
            systemVulkanFallback,
            ssbs,
            ssbsPreload,
        ) {
            val cache = if (shortcut != null) shortcut.pipelineCacheDir else container.desktopPipelineCacheDir
            cache?.path
        }

        return ProcessHelper.execGuest(guest.command, guest.environment, root) { status ->
            synchronized(launchLock) {
                if (id != launchId) return@execGuest
                pid = -1
                ownedLaunchId = null
            }
            terminationCallback?.call(status)
        }
    }

    private fun primaryDns(context: Context): String? {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = connectivity.activeNetwork ?: return null
        return connectivity.getLinkProperties(network)?.dnsServers?.firstOrNull()?.hostAddress
    }

    private fun installFakeInput(nativeLibs: File, guestLibs: File): File {
        val source = File(nativeLibs, "libfakeinput.so")
        val destination = File(guestLibs, source.name)
        if (!source.isFile || !FileUtils.copy(source, destination) || destination.length() == 0L) {
            throw IOException("Could not install libfakeinput.so from $source")
        }
        return destination
    }

    private fun installSsbsPreload(imageFs: ImageFs, nativeLibs: File): String? {
        val ntdll = File(imageFs.winePath, "lib/wine/aarch64-unix/ntdll.so")
        if (FileUtils.fileContainsAny(ntdll, "WINE_FORCE_SSBS")) return null

        val source = File(nativeLibs, "libssbs.so")
        val destination = File(imageFs.libDir, source.name)
        if (source.isFile && !FileUtils.copy(source, destination)) Log.w(TAG, "Could not install libssbs.so")
        return destination.takeIf { it.isFile && it.length() > 0 }?.absolutePath
    }

    private fun makeBox64Executable(root: File) {
        val box64 = File(root, "usr/bin/box64")
        if (box64.exists()) FileUtils.chmod(box64, 0x1ed) // 0755
    }

    private companion object {
        init { System.loadLibrary("guest_runtime") }
        const val TAG = "GuestProgramLauncherComponent"
        const val ARM64EC_TRANSLATOR_KEY = "Software\\Microsoft\\Wow64\\amd64"
        const val INSTALL_BOX = 1
        const val INSTALL_FEX = 2
        val launchLock = Any()
        var pid = -1
        var launchId = 0L

        @JvmStatic private external fun nativePreloadList(
            guestLibraryDirectory: String, fakeInputLibrary: String
        ): Array<String>
        @JvmStatic private external fun nativeTranslatorInstallPlan(
            arm64EC: Boolean, storedBox: String, requestedBox: String, boxPresent: Boolean,
            storedFex: String, requestedFex: String, fexPrefixReady: Boolean, fexUnixReady: Boolean,
        ): Int
    }
}
