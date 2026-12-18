package com.winlite.ui.dialogs

import android.app.Activity
import android.view.View
import com.winlite.R
import com.winlite.input.math.Mathf
import com.winlite.ui.ThemedDownloadProgressHost

class DownloadProgressDialog(private val activity: Activity) {
    private var overlay: View? = null

    fun show() = show(0, null)

    fun show(textResId: Int) = show(textResId, null)

    fun show(onCancelCallback: Runnable?) = show(0, onCancelCallback)

    fun show(textResId: Int, onCancelCallback: Runnable?) {
        if (isShowing()) return
        close()
        val message = activity.getString(if (textResId > 0) textResId else R.string.downloading_file)
        overlay = ThemedDownloadProgressHost.show(activity, message, onCancelCallback)
    }

    fun setProgress(progress: Int) {
        val view = overlay ?: return
        ThemedDownloadProgressHost.setProgress(view, Mathf.clamp(progress, 0, 100))
    }

    fun close() {
        try {
            ThemedDownloadProgressHost.dismiss(overlay)
        } catch (_: Exception) {
            // An overlay detached during activity teardown can already be gone.
        }
        overlay = null
    }

    fun setMessage(textResId: Int) {
        if (textResId > 0) {
            ThemedDownloadProgressHost.setMessage(overlay, activity.getString(textResId))
        }
    }

    fun closeOnUiThread() = activity.runOnUiThread(::close)

    fun isShowing(): Boolean = ThemedDownloadProgressHost.isShowing(overlay)
}
