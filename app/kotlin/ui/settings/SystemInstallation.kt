package com.winlite.ui.settings

import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.winlite.R
import com.winlite.components.ImageFs
import com.winlite.components.ImageFsInstaller
import com.winlite.components.ImageFsInstaller.Stage
import com.winlite.platform.AppUtils
import com.winlite.platform.ApplicationTasks
import com.winlite.ui.dialogs.DownloadProgressDialog
import com.winlite.ui.toast.WinToast
import com.winlite.ui.uiStr

internal object SystemInstallation {
    fun installIfNeeded(activity: AppCompatActivity, finished: () -> Unit): Boolean {
        val imageFs = ImageFs.find(activity)
        if (imageFs.isValid && imageFs.version >= ImageFsInstaller.LATEST_VERSION) return false
        install(activity, finished)
        return true
    }

    fun install(activity: AppCompatActivity, finished: (() -> Unit)? = null) {
        AppUtils.keepScreenOn(activity)
        val dialog = DownloadProgressDialog(activity)
        dialog.show(R.string.installing_system_files)
        var current = Stage.SYSTEM
        ImageFsInstaller.install(activity, { stage, progress ->
            ApplicationTasks.post(activity) {
                if (current != stage) {
                    current = stage
                    dialog.setMessage(when (stage) {
                        Stage.SYSTEM -> R.string.installing_system_files
                        Stage.WINE -> R.string.installing_wine_files
                        Stage.DRIVERS -> R.string.installing_drivers_files
                    })
                }
                dialog.setProgress(progress)
            }
        }) { success ->
            ApplicationTasks.post(activity) {
                val message = if (success) R.string.ui_system_files_installed else R.string.ui_unable_install_system_files
                WinToast.show(activity, uiStr(message), Toast.LENGTH_SHORT)
                dialog.close()
                finished?.invoke()
            }
        }
    }
}
