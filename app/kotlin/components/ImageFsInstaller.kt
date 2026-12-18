package com.winlite.components

import android.content.Context
import android.os.SystemClock
import com.winlite.R
import com.winlite.audio.ALSAComponent
import com.winlite.components.content.AdrenotoolsManager
import com.winlite.container.AppDefaults
import com.winlite.container.ContainerManager
import com.winlite.platform.ApplicationTasks
import com.winlite.runtime.wine.WineRuntimeGuard
import com.winlite.storage.FileUtils
import com.winlite.storage.NativeFileIndex
import com.winlite.storage.OnExtractFileListener
import com.winlite.storage.TarCompressorUtils
import java.io.File

object ImageFsInstaller {
    const val LATEST_VERSION: Byte = 22
    private const val IMAGE_ASSET = "imagefs.tar.zst"
    private const val COMPRESSION_RATIO = 22
    private val installations = ApplicationTasks(1)

    enum class Stage { SYSTEM, WINE, DRIVERS }

    @JvmStatic
    fun installWineArchive(context: Context, version: String, archiveFile: File?): Boolean {
        val output = File(ImageFs.find(context).rootDir, "opt/$version")
        FileUtils.delete(output)
        output.mkdirs()
        val success = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, archiveFile, output) ||
            TarCompressorUtils.extract(TarCompressorUtils.Type.XZ, archiveFile, output)
        if (!success) FileUtils.delete(output)
        return success
    }

    @JvmStatic
    fun installWineFromAssets(context: Context, progress: ((Int) -> Unit)? = null): Boolean {
        val versions = context.resources.getStringArray(R.array.wine_entries)
        val root = ImageFs.find(context).rootDir

        for (version in versions) {
            val output = File(root, "opt/$version")
            output.mkdirs()
            val asset = "$version.tar.zst"
            if (!TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, asset, output,
                    assetProgress(context, progress, asset))) return false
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
        onFinished: (Boolean) -> Unit,
    ) {
        val app = context.applicationContext
        AppDefaults.resetEmulatorsVersion(app)
        installations.launch {
            val success = try {
                val imageFs = ImageFs.find(app)
                clearRootDir(imageFs.rootDir)
                val progress = assetProgress(app, { onProgress(Stage.SYSTEM, it) }, IMAGE_ASSET)
                val extracted = TarCompressorUtils.extract(
                    TarCompressorUtils.Type.ZSTD, app, IMAGE_ASSET, imageFs.rootDir, progress
                ) && ALSAComponent.install(app, imageFs.rootDir)
                extracted && installWineFromAssets(app) { onProgress(Stage.WINE, it) } &&
                    installDriversFromAssets(app) { onProgress(Stage.DRIVERS, it) } &&
                    finishInstallation(app, imageFs)
            } catch (error: Exception) {
                android.util.Log.e("ImageFsInstaller", "Installation failed", error)
                false
            }
            onFinished(success)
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

    private fun finishInstallation(context: Context, imageFs: ImageFs): Boolean {
        if (!FileUtils.symlink("libSDL2-2.0.so", File(imageFs.libDir, "libSDL2-2.0.so.0").absolutePath)) return false
        for (container in ContainerManager(context).containers) {
            container.putExtra("imgVersion", null)
            if (!container.saveData()) return false
        }
        return imageFs.createImgVersionFile(LATEST_VERSION.toInt())
    }

    private fun clearRootDir(rootDir: File) {
        if (!rootDir.isDirectory) {
            rootDir.mkdirs()
            return
        }
        for (file in NativeFileIndex.entries(rootDir).orEmpty()) {
            if (!file.isDirectory || file.name != "home") FileUtils.delete(file)
        }
    }
}
