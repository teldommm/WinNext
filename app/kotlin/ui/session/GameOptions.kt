package ui.session

import container.Container
import android.content.Context
import app.resources.R
import container.Shortcut
import ui.toast.WinToast

internal fun Boolean.flag() = if (this) "1" else "0"

internal fun Shortcut.saveGameOptions(context: Context, vararg changes: Pair<String, String?>): Boolean {
    if (changes.isEmpty() || saveLiveOptions(*changes)) return true
    WinToast.show(context, R.string.ui_shortcut_save_failed)
    return false
}

internal fun Container.saveSessionOptions(context: Context, game: Shortcut?, vararg changes: Pair<String, String?>): Boolean {
    if (changes.isEmpty()) return true
    if (game != null) {
        return game.saveGameOptions(context, *changes)
    }
    val before = changes.associate { it.first to getExtra(it.first, null) }
    changes.forEach { (key, value) -> putExtra(key, value) }
    if (!saveSessionData()) {
        before.forEach { (key, value) -> putExtra(key, value) }
        WinToast.show(context, R.string.ui_container_save_failed)
        return false
    }
    return true
}
