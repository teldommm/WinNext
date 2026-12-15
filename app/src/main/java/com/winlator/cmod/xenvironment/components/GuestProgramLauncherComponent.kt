package com.winlator.cmod.xenvironment.components

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import androidx.preference.PreferenceManager
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.contents.ContentProfile.ContentType
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.core.Callback
import com.winlator.cmod.core.DefaultVersion
import com.winlator.cmod.core.EnvVars
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.core.LaunchEnvironment
import com.winlator.cmod.core.OnExtractFileListener
import com.winlator.cmod.core.ProcessHelper
import com.winlator.cmod.core.RuntimeSelection
import com.winlator.cmod.core.TarCompressorUtils
import com.winlator.cmod.core.TranslatorPresets
import com.winlator.cmod.core.WineInfo
import com.winlator.cmod.core.WineRegistryEditor
import com.winlator.cmod.ssbs.ForceSsbs
import com.winlator.cmod.xconnector.UnixSocketConfig
import com.winlator.cmod.xenvironment.EnvironmentComponent
import com.winlator.cmod.xenvironment.ImageFs
import java.io.File
import java.io.IOException
import java.io.UncheckedIOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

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
            if (wineInfo.isArm64EC) extractEmulatorsDlls() else extractBox64Files()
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
            TarCompressorUtils.Type.ZSTD, environment.context, bundledAsset, root, fexcoreLayout(root, destination),
        )
    }

    private fun fexcoreUnixLibDir(): File = File(environment.imageFs.rootDir, FEXCORE_UNIX_LIB_DIR)

    /**
     * Bundled FEXCore packages place system32 DLLs in the prefix and aarch64-unix libraries in ImageFs.
     * Flat packages carry their DLLs at the archive root.
     */
    private fun fexcoreLayout(root: File, system32: File): OnExtractFileListener {
        val base = root.toPath().toAbsolutePath().normalize()
        val unixLibs = fexcoreUnixLibDir()
        return OnExtractFileListener { file, _ ->
            val path = file.toPath().toAbsolutePath().normalize()
            if (!path.startsWith(base)) return@OnExtractFileListener null
            val name = base.relativize(path).toString()
            val target = when {
                name == "system32" || name == "aarch64-unix" -> null
                name.startsWith("system32/") -> File(system32, name.removePrefix("system32/"))
                name.startsWith("aarch64-unix/") -> File(unixLibs, name.removePrefix("aarch64-unix/"))
                else -> File(system32, name)
            }
            target?.parentFile?.mkdirs()
            target
        }
    }

    private fun extractBox64Files() {
        val root = environment.imageFs.rootDir
        val version = translators.boxVersion
        if (container.getExtra("box64Version") != version) {
            val applied = applyRuntimeContent(ContentType.CONTENT_TYPE_BOX64, version, "box64/box64-$version.tzst", root)
            if (applied) {
                container.putExtra("box64Version", version)
                container.saveData()
            } else {
                Log.e(TAG, "Unable to apply Box64 version $version")
            }
        }
        makeBox64Executable(root)
    }

    private fun extractEmulatorsDlls() {
        // Use the active container's real directory when the xuser alias points to it.
        val system32 = File(container.rootDir, ".wine/drive_c/windows/system32")
        val boxVersion = translators.boxVersion
        val fexVersion = translators.fexVersion
        var changed = false

        if (container.getExtra("box64Version") != boxVersion) {
            val applied = applyRuntimeContent(
                ContentType.CONTENT_TYPE_WOWBOX64, boxVersion, "wowbox64/wowbox64-$boxVersion.tzst", system32,
            )
            if (applied) {
                container.putExtra("box64Version", boxVersion)
                changed = true
            } else {
                Log.e(TAG, "Unable to apply WOWBox64 version $boxVersion")
            }
        }

        val fexProfile = RuntimeSelection.installedTranslator(contentsManager, ContentType.CONTENT_TYPE_FEXCORE, fexVersion)
        val missingPackageFiles = fexProfile != null && !contentsManager.isContentApplied(fexProfile)
        // Reinstalling ImageFs can remove these libraries without changing the container's saved version.
        val unixProbe = File(fexcoreUnixLibDir(), FEXCORE_UNIX_LIB_PROBE)
        val missingUnixLibraries = container.getExtra("fexcoreUnixLibs") == "1" && !unixProbe.isFile
        if (container.getExtra("fexcoreVersion") != fexVersion || missingPackageFiles || missingUnixLibraries) {
            val applied = applyRuntimeContent(
                ContentType.CONTENT_TYPE_FEXCORE, fexVersion, "fexcore/fexcore-$fexVersion.tzst", system32,
            )
            if (applied) {
                container.putExtra("fexcoreVersion", fexVersion)
                container.putExtra("fexcoreUnixLibs", if (unixProbe.isFile) "1" else "0")
                changed = true
            } else {
                Log.e(TAG, "Unable to apply FEXCore version $fexVersion")
            }
        }
        if (changed) container.saveData()
    }

    class TranslatorSetupException internal constructor(cause: IOException) : IOException(cause.message, cause)

    @Throws(TranslatorSetupException::class)
    fun prepareX64Translator() {
        if (!wineInfo.isArm64EC) return
        val prefix = File(envVars["WINEPREFIX"].ifEmpty { environment.imageFs.wineprefix })
        try {
            configureX64Translator(prefix)
        } catch (error: IOException) {
            throw TranslatorSetupException(error)
        } catch (error: UncheckedIOException) {
            throw TranslatorSetupException(error.cause ?: IOException(error))
        }
    }

    private fun configureX64Translator(prefix: File) {
        val box64EC = translators.emulator64 == Container.EMULATOR64_BOX64EC
        val systemReg = File(prefix, "system.reg")
        if (!systemReg.isFile) {
            if (box64EC) throw IOException("Box64EC requires an initialized Wine prefix: $prefix")
            return
        }

        if (box64EC) installBox64EC(File(prefix, "drive_c/windows/system32/$BOX64EC_DLL"))

        val wanted = if (box64EC) BOX64EC_DLL else FEXCORE_X64_DLL
        var changed = false
        val selected = WineRegistryEditor(systemReg).use { registry ->
            val current = registry.getStringValue(ARM64EC_TRANSLATOR_KEY, null).orEmpty()
            val replace = box64EC || translators.explicitEmulator64 || current.isEmpty() ||
                current.equals(BOX64EC_DLL, ignoreCase = true)
            if (!replace || current.equals(wanted, ignoreCase = true)) current
            else {
                registry.setStringValue(ARM64EC_TRANSLATOR_KEY, null, wanted)
                changed = true
                wanted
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

    private fun installBox64EC(dll: File) {
        val system32 = checkNotNull(dll.parentFile)
        val staged = File.createTempFile("box64ec-", ".tmp", system32)
        try {
            val asset = "wowbox64/box64ec-${DefaultVersion.BOX64EC}.tzst"
            val extracted = TarCompressorUtils.extract(
                TarCompressorUtils.Type.ZSTD, environment.context, asset, system32,
            ) { file, _ -> staged.takeIf { file.name == BOX64EC_DLL } }
            if (!extracted || staged.length() == 0L) throw IOException("Could not extract bundled translator $asset")
            Files.move(staged.toPath(), dll.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            staged.delete()
        }
    }

    private fun execGuestProgram(id: Long): Int {
        val context = environment.context
        val imageFs = environment.imageFs
        val root = imageFs.rootDir
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        val nativeLibs = File(context.applicationInfo.nativeLibraryDir)
        val guestLibs = imageFs.libDir
        val preloads = buildList {
            File(guestLibs, "libandroid-sysvshm.so").takeIf(File::exists)?.let { add(it.path) }
            installFakeInput(nativeLibs, guestLibs).takeIf(File::exists)?.let { add(it.absolutePath) }
            firstExistingLibrary(File("/system/lib64/libjpeg.so"), File("/system_ext/lib64/libjpeg.so"))?.let(::add)
            firstExistingLibrary(
                File("/system/lib64/libcrypto.so"), File("/system_ext/lib64/libcrypto.so"), File(guestLibs, "libcrypto.so.3"),
            )?.let(::add)
        }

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
            root.path + UnixSocketConfig.SYSVSHM_SERVER_PATH, input.absolutePath, preloads.toTypedArray(),
        )
        val guest = LaunchEnvironment.guest(
            envVars,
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

        makeBox64Executable(root)
        return ProcessHelper.execGuest(guest.command, guest.environment, root) { status ->
            synchronized(launchLock) {
                if (id != launchId) return@execGuest
                pid = -1
                ownedLaunchId = null
            }
            terminationCallback?.call(status)
        }
    }

    private fun firstExistingLibrary(vararg files: File): String? =
        files.firstOrNull(File::exists)?.absolutePath

    private fun primaryDns(context: Context): String? {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = connectivity.activeNetwork ?: return null
        return connectivity.getLinkProperties(network)?.dnsServers?.firstOrNull()?.hostAddress
    }

    private fun installFakeInput(nativeLibs: File, guestLibs: File): File {
        val source = File(nativeLibs, "libfakeinput.so")
        val destination = File(guestLibs, source.name)
        if (!source.isFile || !FileUtils.copy(source, destination)) {
            Log.e(TAG, "Could not install libfakeinput.so from $source")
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
        const val TAG = "GuestProgramLauncherComponent"
        const val FEXCORE_UNIX_LIB_DIR = "usr/lib/wine/aarch64-unix"
        const val FEXCORE_UNIX_LIB_PROBE = "libwow64fex.so"
        const val ARM64EC_TRANSLATOR_KEY = "Software\\Microsoft\\Wow64\\amd64"
        const val BOX64EC_DLL = "box64ec.dll"
        const val FEXCORE_X64_DLL = "libarm64ecfex.dll"
        val launchLock = Any()
        var pid = -1
        var launchId = 0L
    }
}
