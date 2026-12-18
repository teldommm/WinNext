package components

import android.content.Context
import android.os.SystemClock
import android.system.Os
import android.system.ErrnoException
import app.resources.R
import audio.ALSAComponent
import components.content.AdrenotoolsManager
import container.AppDefaults
import container.ContainerManager
import platform.ApplicationTasks
import runtime.guest.GuestProcesses
import runtime.wine.WineRuntimeGuard
import storage.FileUtils
import storage.NativeFiles
import storage.NativeFileIndex
import storage.OnExtractFileListener
import storage.TarCompressorUtils
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

object ImageFsInstaller {
    const val LATEST_VERSION: Byte = 22
    private const val IMAGE_ASSET = "imagefs.tar.zst"
    private const val COMPRESSION_RATIO = 22
    private val installations = ApplicationTasks(1)
    private val coreInstalling = java.util.concurrent.atomic.AtomicBoolean(false)

    enum class Stage { SYSTEM, WINE, DRIVERS }

    private fun present(file: File): Boolean {
        if (Files.exists(file.toPath(), NOFOLLOW_LINKS)) return true
        check(Files.notExists(file.toPath(), NOFOLLOW_LINKS)) { "Cannot inspect $file" }
        return false
    }

    private fun ensureDirectory(file: File) {
        check(!FileUtils.isSymlink(file) && (file.isDirectory || file.mkdirs())) { "Cannot prepare $file" }
    }

    private fun remove(file: File) {
        check(!present(file) || (FileUtils.delete(file) && !present(file))) { "Cannot remove $file" }
    }

    private fun move(from: File, to: File) {
        check(!present(to)) { "Cannot publish $to" }
        NativeFiles.renameNoReplace(
            NativeFiles.path(File(from.parentFile!!.canonicalFile, from.name)),
            NativeFiles.path(File(to.parentFile!!.canonicalFile, to.name)),
        )
    }

    private fun runtimeDir(context: Context, version: String): File {
        require(version.matches(Regex("(wine|proton)-[A-Za-z0-9._-]+"))) { "Invalid runtime identifier" }
        val opt = File(ImageFs.find(context).rootDir, "opt")
        ensureDirectory(opt)
        return File(opt, version)
    }

    // These are the executable and core DLL paths in the verified bundled archive.
    private val bundledExecutables = listOf("bin/wine", "bin/wineserver", "bin/wine-preloader", "bin/wineboot",
        "lib/wine/aarch64-unix/ntdll.so")
    private val bundledLibraries = listOf("lib/wine/i386-windows/ntdll.dll", "lib/wine/aarch64-windows/ntdll.dll",
        "lib/wine/i386-windows/kernel32.dll", "lib/wine/aarch64-windows/kernel32.dll",
        "lib/wine/aarch64-windows/wineboot.exe", "share/wine/nls/normidna.nls")

    private fun completeRuntime(dir: File, version: String): Boolean {
        if (!dir.isDirectory || FileUtils.isSymlink(dir)) return false
        if (version != ProtonPackageManager.DEFAULT_IDENTIFIER) {
            // External packages can have a different layout; only validate the known bundled package here.
            return NativeFileIndex.populated(dir)
        }
        fun valid(path: String, executable: Boolean): Boolean {
            val file = File(dir, path)
            return file.isFile && file.length() > 0 && file.canonicalFile.toPath().startsWith(dir.canonicalFile.toPath()) &&
                (!executable || (Os.stat(file.path).st_mode and 0x49) != 0)
        }
        return bundledExecutables.all { valid(it, true) } && bundledLibraries.all { valid(it, false) }
    }

    @JvmStatic
    fun isRuntimeInstalled(context: Context, version: String): Boolean = try {
        val dir = File(ImageFs.find(context).rootDir, "opt/$version")
        version.matches(Regex("(wine|proton)-[A-Za-z0-9._-]+")) && completeRuntime(dir, version)
    } catch (_: IOException) {
        false
    } catch (_: ErrnoException) {
        false
    }

    private fun recoverRuntime(output: File, staged: File, previous: File, version: String) {
        if (present(previous)) {
            if (completeRuntime(output, version)) {
                remove(previous)
            } else {
                remove(output)
                move(previous, output)
            }
        }
        remove(staged)
    }

    private fun publishRuntime(context: Context, version: String, extract: (File) -> Boolean): Boolean {
        val output = runtimeDir(context, version)
        val staged = File(output.parentFile, ".install-$version")
        val previous = File(output.parentFile, ".previous-$version")
        recoverRuntime(output, staged, previous, version)
        ensureDirectory(staged)
        try {
            if (!extract(staged) || !completeRuntime(staged, version)) return false
            if (present(output)) move(output, previous)
            try {
                move(staged, output)
            } catch (failure: Exception) {
                if (present(previous)) move(previous, output)
                throw failure
            }
            remove(previous)
            return true
        } finally {
            remove(staged)
        }
    }

    private fun runtimeOperation(action: () -> Boolean): Boolean = try {
        GuestProcesses.withContainerEdits(GuestProcesses.SHARED_RUNTIME, operation = action) ?: false
    } catch (error: Exception) {
        android.util.Log.e("ImageFsInstaller", "File installation operation failed", error)
        false
    }

    @JvmStatic
    fun installWineArchive(context: Context, version: String, archiveFile: File?): Boolean = runtimeOperation {
        if (archiveFile?.isFile != true) return@runtimeOperation false
        publishRuntime(context, version) { staged ->
            if (TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, archiveFile, staged)) true
            else {
                // A failed attempt may have emitted files. Never mix the two codecs.
                remove(staged)
                ensureDirectory(staged)
                TarCompressorUtils.extract(TarCompressorUtils.Type.XZ, archiveFile, staged)
            }
        }
    }

    @JvmStatic
    fun deleteRuntime(context: Context, version: String): Boolean = runtimeOperation {
        if (WineRuntimeGuard.isInUse(context, version)) return@runtimeOperation false
        val output = runtimeDir(context, version)
        recoverRuntime(output, File(output.parentFile, ".install-$version"),
            File(output.parentFile, ".previous-$version"), version)
        remove(output)
        true
    }

    @JvmStatic
    fun installWineFromAssets(context: Context, progress: ((Int) -> Unit)? = null): Boolean = runtimeOperation {
        installBundledRuntimes(context, progress)
    }

    private fun installBundledRuntimes(context: Context, progress: ((Int) -> Unit)?): Boolean {
        for (version in context.resources.getStringArray(R.array.wine_entries)) {
            val output = runtimeDir(context, version)
            recoverRuntime(output, File(output.parentFile, ".install-$version"),
                File(output.parentFile, ".previous-$version"), version)
            if (isRuntimeInstalled(context, version)) continue
            val asset = "$version.tar.zst"
            if (!publishRuntime(context, version) { staged ->
                TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, asset, staged,
                    assetProgress(context, progress, asset))
            }) return false
        }
        return WineRuntimeGuard.isBundledMainInstalled(context)
    }

    private fun installDriversFromAssets(context: Context, progress: ((Int) -> Unit)? = null): Boolean {
        val manager = AdrenotoolsManager(context)
        val drivers = context.resources.getStringArray(R.array.wrapper_graphics_driver_version_entries)
        for (driver in drivers) {
            if (driver.equals("System", ignoreCase = true) || !manager.isFromResources(driver)) continue
            if (!manager.extractDriverFromResources(driver,
                    assetProgress(context, progress, manager.getAssetPath(driver)))) return false
        }
        return true
    }

    /** Callbacks run on the installation worker. The caller owns lifecycle and presentation. */
    fun install(
        context: Context,
        onProgress: (Stage, Int) -> Unit,
        force: Boolean = false,
        onFinished: (Boolean) -> Unit,
    ) {
        val app = context.applicationContext
        if (!coreInstalling.compareAndSet(false, true)) {
            onFinished(false)
            return
        }
        installations.launch {
            val success = try {
                runtimeOperation { installCore(app, onProgress, force) }
            } finally {
                coreInstalling.set(false)
            }
            onFinished(success)
        }
    }

    // The verified image archive has only these replaceable top-level system entries.
    // home, storage, opt, .winlator and other user directories stay in place.
    private val systemEntries = listOf("usr", "bin", "etc", "lib", "share", "tmp", "var")
    private fun stageDir(imageFs: ImageFs) = File(imageFs.rootDir.parentFile, ".imagefs-stage")
    private fun previousDir(imageFs: ImageFs) = File(imageFs.rootDir.parentFile, ".imagefs-previous")

    internal fun hasCoreTransaction(imageFs: ImageFs): Boolean = try {
        val opt = File(imageFs.rootDir, "opt")
        val version = ProtonPackageManager.DEFAULT_IDENTIFIER
        present(stageDir(imageFs)) || present(previousDir(imageFs)) ||
            present(File(opt, ".install-$version")) || present(File(opt, ".previous-$version"))
    } catch (_: Exception) {
        true
    }

    private fun recoverCore(imageFs: ImageFs) {
        val staged = stageDir(imageFs)
        val previous = previousDir(imageFs)
        if (present(previous)) {
            // The marker is moved before any system entry and written last on commit.
            if (!present(imageFs.imgVersionFile)) {
                for (name in systemEntries.asReversed()) {
                    val live = File(imageFs.rootDir, name)
                    val prepared = File(staged, name)
                    val old = File(previous, name)
                    // Put a newly published entry back into staging before restoring the old one.
                    // This makes rollback safe to repeat after process death.
                    if (!present(prepared) && present(live)) move(live, prepared)
                    if (present(old)) move(old, live)
                }
                val marker = File(previous, "imgVersion")
                if (present(marker)) move(marker, imageFs.imgVersionFile)
            }
            remove(previous)
        }
        remove(staged)
    }

    private fun installCore(context: Context, onProgress: (Stage, Int) -> Unit, force: Boolean): Boolean {
        val imageFs = ImageFs.find(context)
        val root = imageFs.rootDir
        ensureDirectory(root)
        ensureDirectory(imageFs.configDir)
        recoverCore(imageFs)
        for (version in context.resources.getStringArray(R.array.wine_entries)) {
            val output = runtimeDir(context, version)
            recoverRuntime(output, File(output.parentFile, ".install-$version"),
                File(output.parentFile, ".previous-$version"), version)
        }
        if (!force && imageFs.isValid && imageFs.version >= LATEST_VERSION) return true
        // Explicitly inventory preserved data and check staging space before touching the live system.
        checkNotNull(root.listFiles()) { "Cannot list ImageFS" }
        for (directory in listOf("home", "opt", "storage")) {
            val file = File(root, directory)
            ensureDirectory(file)
            checkNotNull(file.listFiles()) { "Cannot list $file" }
        }
        val compressedSize = FileUtils.getSize(context, IMAGE_ASSET)
        // The current 140 MB asset expands to about 445 MB. Reserve extra metadata/headroom.
        check(compressedSize > 0 && root.usableSpace >= compressedSize * 4) { "Insufficient space to prepare ImageFS" }
        val staged = stageDir(imageFs)
        val previous = previousDir(imageFs)
        ensureDirectory(staged)
        try {
            val extracted = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, IMAGE_ASSET,
                staged, assetProgress(context, { onProgress(Stage.SYSTEM, it) }, IMAGE_ASSET))
            if (!extracted || !ALSAComponent.install(context, staged)) return false
            check(systemEntries.all { present(File(staged, it)) } && File(staged, "usr/bin").isDirectory &&
                File(staged, "usr/lib").isDirectory) { "Incomplete ImageFS archive" }
            if (!FileUtils.symlink("libSDL2-2.0.so", File(staged, "usr/lib/libSDL2-2.0.so.0").absolutePath)) return false
            if (!installBundledRuntimes(context) { onProgress(Stage.WINE, it) } ||
                !installDriversFromAssets(context) { onProgress(Stage.DRIVERS, it) }) return false
            val winetricks = File(root, "opt/winetricks")
            if (!present(winetricks)) move(File(staged, "opt/winetricks"), winetricks)
            ensureDirectory(previous)
            try {
                if (present(imageFs.imgVersionFile)) move(imageFs.imgVersionFile, File(previous, "imgVersion"))
                for (name in systemEntries) {
                    val live = File(root, name)
                    if (present(live)) move(live, File(previous, name))
                    move(File(staged, name), live)
                }
                // The shared lease excludes all container edits while these settings are saved.
                for (container in ContainerManager(context).containers) {
                    container.putExtra("imgVersion", null)
                    if (!container.saveSessionData()) throw IOException("Cannot reset container image version")
                }
                if (!AppDefaults.resetEmulatorsVersion(context) || !imageFs.createImgVersionFile(LATEST_VERSION.toInt())) {
                    throw IOException("Cannot publish ImageFS version")
                }
            } finally {
                recoverCore(imageFs)
            }
            return true
        } finally {
            // An uncommitted transaction with a failed rollback must remain recoverable.
            if (!present(previous)) remove(staged)
        }
    }

    private fun assetProgress(context: Context, report: ((Int) -> Unit)?, asset: String): OnExtractFileListener? {
        if (report == null) return null
        report(0)
        val estimate = (FileUtils.getSize(context, asset) * (100f / COMPRESSION_RATIO)).toLong()
        if (estimate <= 0) return null
        var total = 0L
        var lastDispatch = 0L
        var previous = 0
        return OnExtractFileListener { file, size ->
            if (size > 0) {
                total += size
                val progress = (total.toDouble() / estimate * 100).toInt().coerceAtMost(100)
                val now = SystemClock.uptimeMillis()
                if (progress > previous && (progress == 100 || now - lastDispatch >= 120L)) {
                    previous = progress
                    lastDispatch = now
                    report(progress)
                }
            }
            file
        }
    }

}
