package ui.session

import container.Container
import input.InputDefaults
import input.InputPreferences
import input.xinput.DirectXInput
import runtime.LaunchOverrides
import runtime.guest.WinHandler
import ui.hud.HudView
import ui.hud.OverlayOptions
import android.content.Context
import app.resources.R
import container.Shortcut
import ui.toast.WinToast

internal val launchKeys = InputDefaults.fields.keys + OverlayOptions.keys +
    (0 until WinHandler.MAX_CONTROLLERS).map { "vibration_slot_$it" }

internal fun Boolean.flag() = if (this) "1" else "0"

// Compare with the effective parent, including defaults absent from the container file.
internal fun Container.launchValues(context: Context, keys: Collection<String>): Map<String, String> {
    val input = if (keys.any { it in InputDefaults.fields }) {
        InputPreferences(context).resolve(::getExtra) { "" }.options()
    } else emptyMap()
    return keys.associateWith { key ->
        input[key] ?: when {
            key in OverlayOptions.keys -> OverlayOptions.resolve(key, null, getExtra(key))
            key.startsWith("vibration_slot_") -> if (getExtra(key) == "0") "0" else "1"
            key == "exclusiveXInput" -> isExclusiveXInput.flag()
            key == "inputType" -> inputType.toString()
            key == DirectXInput.EXTRA_ENABLED -> DirectXInput.isEnabled(this, null).flag()
            key in HudView.gameKeys -> getExtra(key, null) ?: HudView.defaultValue(key)
            else -> getExtra(key)
        }
    }
}

internal fun Shortcut.saveGameOptions(context: Context, vararg changes: Pair<String, String?>): Boolean {
    if (changes.isEmpty() || saveLiveOptions(*changes)) return true
    WinToast.show(context, R.string.ui_shortcut_save_failed)
    return false
}

internal fun Container.saveSessionOptions(context: Context, game: Shortcut?, vararg changes: Pair<String, String?>): Boolean {
    if (changes.isEmpty()) return true
    if (game != null) {
        val parent = launchValues(context, changes.map { it.first })
        val differences = changes.map { (key, value) -> key to LaunchOverrides.difference(value, parent.getValue(key)) }
        return game.saveGameOptions(context, *differences.toTypedArray())
    }
    val before = changes.associate { it.first to getExtra(it.first, null) }
    val defaults = InputPreferences(context).resolve({ "" }, { "" }).options()
    changes.forEach { (key, value) ->
        putExtra(key, LaunchOverrides.difference(value, defaults[key]))
    }
    if (!saveSessionData()) {
        before.forEach { (key, value) -> putExtra(key, value) }
        WinToast.show(context, R.string.ui_container_save_failed)
        return false
    }
    return true
}
