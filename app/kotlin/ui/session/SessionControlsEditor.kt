package com.winlite.ui.session

import android.widget.FrameLayout
import com.winlite.XServerDisplayActivity
import com.winlite.inputcontrols.ControlsProfile
import com.winlite.ui.inputcontrols.ControlsEditorController

internal class SessionControlsEditor(
    activity: XServerDisplayActivity,
    private val root: FrameLayout,
    profile: ControlsProfile,
    onDone: () -> Unit
) {
    private val host = FrameLayout(activity).apply {
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )
        // Block touches that the canvas and toolbar do not consume.
        isClickable = true
    }
    private val editor: ControlsEditorController

    init {
        root.addView(host)
        editor = ControlsEditorController(activity, host, profile, true, Runnable(onDone))
    }

    val profileId: Int
        get() = editor.getProfileId()

    fun showMixWarningIfNeeded() = editor.showMixWarningIfNeeded()

    fun dismissSettings(): Boolean {
        if (!editor.isSettingsOpen()) return false
        editor.closeSettings()
        return true
    }

    fun release() {
        editor.flush()
        editor.release()
        root.removeView(host)
    }
}
