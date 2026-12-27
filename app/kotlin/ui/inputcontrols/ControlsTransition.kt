package ui.inputcontrols

import android.app.Activity
import android.os.Build
import app.resources.R
import ui.theme.ThemeManager

internal inline fun Activity.finishWithControlsTransition(finishActivity: () -> Unit) {
    val animate = !ThemeManager.reducedMotion
    val enter = if (animate) R.anim.shared_axis_pop_enter else 0
    val exit = if (animate) R.anim.shared_axis_pop_exit else 0
    if (Build.VERSION.SDK_INT >= 34) {
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, enter, exit)
        finishActivity()
    } else {
        finishActivity()
        @Suppress("DEPRECATION")
        overridePendingTransition(enter, exit)
    }
}
