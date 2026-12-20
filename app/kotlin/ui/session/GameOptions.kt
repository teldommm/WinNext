package ui.session

import container.Container
import android.content.Context
import app.resources.R
import container.Shortcut
import ui.toast.WinToast

internal fun Boolean.flag() = if (this) "1" else "0"

internal fun Shortcut?.saveGameOptions(context: Context, vararg changes: Pair<String, String?>) {
    if (this == null || changes.isEmpty()) return
    if (!saveLiveOptions(*changes)) WinToast.show(context, R.string.ui_shortcut_save_failed)
}

internal fun Container.saveSessionOptions(context: Context, game: Shortcut?, vararg changes: Pair<String, String?>) {
    if (changes.isEmpty()) return
    if (game != null) {
        game.saveGameOptions(context, *changes)
        return
    }
    val before = changes.associate { it.first to getExtra(it.first, null) }
    changes.forEach { (key, value) -> putExtra(key, value) }
    if (!saveSessionData()) {
        before.forEach { (key, value) -> putExtra(key, value) }
        WinToast.show(context, R.string.ui_container_save_failed)
    }
}
