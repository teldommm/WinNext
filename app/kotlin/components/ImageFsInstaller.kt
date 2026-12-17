package com.winlator.cmod.xenvironment

import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.contents.AdrenotoolsManager
import com.winlator.cmod.core.WineRuntimeGuard
import com.winlator.cmod.core.AppDefaults
import com.winlator.cmod.core.AppUtils
import com.winlator.cmod.core.ApplicationTasks
import com.winlator.cmod.core.DownloadProgressDialog
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.NativeFileIndex
import com.winlator.cmod.core.OnExtractFileListener
import com.winlator.cmod.core.TarCompressorUtils
import com.winlator.cmod.ui.UiStrings
import com.winlator.cmod.ui.toast.WinToast
import com.winlator.cmod.xenvironment.components.ALSAComponent
import java.io.File

object ImageFsInstaller {
    const val LATEST_VERSION: Byte = 22
    private const val IMAGE_ASSET = "imagefs.tar.zst"
    private const val COMPRESSION_RATIO = 22
    private val installations = ApplicationTasks(1)

    fun interface onInstallationFinish {
        fun call()
    }

    interface InstallationProgressListener {
        fun onProgress(progress: Int)
        fun onFinished(success: Boolean)
    }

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
    fun installWineFromAssets(dialog: DownloadProgressDialog?, activity: AppCompatActivity): Boolean {
        val versions = activity.resources.getStringArray(R.array.wine_entries)
        val root = ImageFs.find(activity).rootDir
        if (dialog != null) ApplicationTasks.post(activity) { dialog.setMessage(R.string.installing_wine_files) }

        for (version in versions) {
            val output = File(root, "opt/$version")
            output.mkdirs()
            val asset = "$version.tar.zst"
            if (!TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, activity, asset, output,
                    dialogProgress(dialog, activity, asset))) return false
        }
        return WineRuntimeGuard.isBundledMainInstalled(activity)
    }

    private fun installDriversFromAssets(dialog: DownloadProgressDialog?, activity: AppCompatActivity): Boolean {
        if (dialog != null) ApplicationTasks.post(activity) { dialog.setMessage(R.string.installing_drivers_files) }
        val manager = AdrenotoolsManager(activity)
        val drivers = activity.resources.getStringArray(R.array.wrapper_graphics_driver_version_entries)
        for (driver in drivers) {
            if (driver.equals("System", ignoreCase = true) || !manager.isFromResources(driver)) continue
            if (!manager.extractDriverFromResources(driver,
                    dialogProgress(dialog, activity, manager.getAssetPath(driver)))) return false
        }
        return true
    }

    @JvmStatic
    fun installFromAssets(activity: MainActivity, callback: onInstallationFinish?) {
        AppUtils.keepScreenOn(activity)
        val imageFs = ImageFs.find(activity)
        AppDefaults.resetEmulatorsVersion(activity)

        val dialog = DownloadProgressDialog(activity)
        dialog.show(R.string.installing_system_files)
        installations.launch {
            clearRootDir(imageFs.rootDir)
            val progress = dialogProgress(dialog, activity, IMAGE_ASSET)
            val success = extractSystem(activity, imageFs, progress) &&
                installWineFromAssets(dialog, activity) && installDriversFromAssets(dialog, activity) &&
                finishInstallation(activity, imageFs)
            if (success) {
                ApplicationTasks.post(activity) {
                    WinToast.show(activity, UiStrings.get(R.string.ui_system_files_installed), Toast.LENGTH_SHORT)
                }
            } else {
                postInstallFailure(activity)
            }

            ApplicationTasks.post(activity) {
                dialog.close()
                callback?.call()
            }
        }
    }

    @JvmStatic
    fun installFromAssetsSilently(activity: AppCompatActivity, listener: InstallationProgressListener?) {
        AppUtils.keepScreenOn(activity)
        val imageFs = ImageFs.find(activity)
        AppDefaults.resetEmulatorsVersion(activity)

        installations.launch {
            clearRootDir(imageFs.rootDir)
            val contentLength = expandedSize(activity, IMAGE_ASSET)
            var totalSize = 0L
            var lastDispatch = 0L
            var previous = -1
            val extracted = extractSystem(activity, imageFs) { file, size ->
                if (size > 0 && contentLength > 0) {
                    totalSize += size
                    val progress = minOf(75, (totalSize.toFloat() / contentLength * 75).toInt())
                    val now = SystemClock.uptimeMillis()
                    if (progress > previous && (progress >= 75 || progress - previous >= 2) &&
                        now - lastDispatch >= 120L
                    ) {
                        lastDispatch = now
                        previous = progress
                        if (listener != null) ApplicationTasks.post(activity) { listener.onProgress(progress) }
                    }
                }
                file
            }

            val wineInstalled = extracted && installWineFromAssets(null, activity)
            if (wineInstalled && listener != null) ApplicationTasks.post(activity) { listener.onProgress(88) }
            val driversInstalled = wineInstalled && installDriversFromAssets(null, activity)
            if (driversInstalled && listener != null) ApplicationTasks.post(activity) { listener.onProgress(96) }
            val success = driversInstalled && finishInstallation(activity, imageFs)
            if (!success) postInstallFailure(activity)

            ApplicationTasks.post(activity) {
                if (success) listener?.onProgress(100)
                listener?.onFinished(success)
            }
        }
    }

    @JvmStatic
    fun installIfNeeded(activity: MainActivity, callback: onInstallationFinish?): Boolean {
        val imageFs = ImageFs.find(activity)
        if (imageFs.isValid && imageFs.version >= LATEST_VERSION) return false
        installFromAssets(activity, callback)
        return true
    }

    private fun extractSystem(activity: AppCompatActivity, imageFs: ImageFs, progress: OnExtractFileListener): Boolean =
        TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, activity, IMAGE_ASSET, imageFs.rootDir, progress) &&
            ALSAComponent.install(activity, imageFs.rootDir)

    private fun expandedSize(context: Context, asset: String): Long =
        (FileUtils.getSize(context, asset) * (100f / COMPRESSION_RATIO)).toLong()

    private fun dialogProgress(dialog: DownloadProgressDialog?, activity: AppCompatActivity, asset: String): OnExtractFileListener {
        val contentLength = expandedSize(activity, asset)
        var totalSize = 0L
        return OnExtractFileListener { file, size ->
            if (size > 0 && dialog != null) {
                totalSize += size
                val progress = (totalSize.toFloat() / contentLength * 100).toInt()
                ApplicationTasks.post(activity) { dialog.setProgress(progress) }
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

    private fun postInstallFailure(activity: AppCompatActivity) {
        ApplicationTasks.post(activity) {
            WinToast.show(activity, UiStrings.get(R.string.ui_unable_install_system_files), Toast.LENGTH_SHORT)
        }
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
