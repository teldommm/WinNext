package ui.hud

import android.content.Context
import container.Shortcut
import ui.session.saveGameOptions

/** Each game inherits unmodified HUD fields. Desktop keeps edits in memory. */
class HudSettings(private val context: Context, private val game: Shortcut?, private val global: Boolean = false) {
    internal val defaults = context.getSharedPreferences(HudView.PREFS, Context.MODE_PRIVATE)
    private val gameMode = game?.getExtra("hudMode")?.toIntOrNull()?.takeIf { it in 0..2 }
    val modern get() = when (gameMode) {
        1 -> false
        2 -> true
        else -> defaults.getBoolean("hudModern", false)
    }
    val mode get() = gameMode ?: globalMode
    internal val globalMode get() = when {
        !defaults.getBoolean("hudEnabled", false) -> 0
        defaults.getBoolean("hudModern", false) -> 2
        else -> 1
    }
    private val values = mutableMapOf<String, String>()
    internal var onChanged: ((String) -> Unit)? = null

    private fun read(key: String) = values[key] ?: game?.getExtra(key)
    fun getFloat(key: String, fallback: Float) =
        read(key)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: defaults.getFloat(key, fallback)
    fun getInt(key: String, fallback: Int) = read(key)?.toIntOrNull() ?: defaults.getInt(key, fallback)
    fun getBoolean(key: String, fallback: Boolean) =
        read(key)?.toBooleanStrictOrNull() ?: defaults.getBoolean(key, fallback)

    fun put(vararg fields: Pair<String, Any>) {
        if (global) {
            val editor = defaults.edit()
            for ((key, value) in fields) when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Float -> editor.putFloat(key, value)
                else -> error("Unsupported HUD field $key")
            }
            editor.apply()
            return
        }
        val changes = fields.map { (key, value) -> key to value.toString() }
        values.putAll(changes)
        val local = changes.map { (key, value) ->
            key to value.takeUnless { it == HudView.inheritedValue(defaults, key) }
        }
        game.saveGameOptions(context, *local.toTypedArray())
        for ((key, _) in changes) onChanged?.invoke(key)
    }
}
