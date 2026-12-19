package ui.session

import android.content.Context
import app.resources.R
import container.Shortcut
import ui.toast.WinToast

internal fun Boolean.flag() = if (this) "1" else "0"

internal fun Shortcut?.saveGameOptions(context: Context, vararg changes: Pair<String, String?>) {
    if (this == null || changes.isEmpty()) return
    if (!saveLiveOptions(*changes)) WinToast.show(context, R.string.ui_shortcut_save_failed)
}
