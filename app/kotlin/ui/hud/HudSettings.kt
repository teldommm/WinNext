package ui.hud

import android.content.Context
import container.Container
import container.Shortcut
import ui.session.saveSessionOptions

class HudSettings(private val context: Context, private val game: Shortcut?, private val container: Container) {
    internal val defaults = context.getSharedPreferences(HudView.PREFS, Context.MODE_PRIVATE)
    private val values = mutableMapOf<String, String>()
    internal var onChanged: ((String) -> Unit)? = null
    private fun read(key: String): String {
        val local = values[key] ?: game?.getExtra(key, null)
        val parent = container.getExtra(key)
        return if (key in OverlayOptions.keys) OverlayOptions.resolve(key, local, parent) else local ?: parent
    }
    val mode get() = getInt("hudMode", 0).coerceIn(0, 2)
    val modern get() = mode == 2
    fun getFloat(key: String, fallback: Float) = read(key).toFloatOrNull()?.takeIf { it.isFinite() } ?: fallback
    fun getInt(key: String, fallback: Int) = read(key).toIntOrNull() ?: fallback
    fun getBoolean(key: String, fallback: Boolean) = read(key).toBooleanStrictOrNull() ?: fallback

    fun put(vararg fields: Pair<String, Any>): Boolean {
        val changes = fields.map { (key, value) -> key to value.toString() }
        if (!container.saveSessionOptions(context, game, *changes.toTypedArray())) return false
        values.putAll(changes)
        for ((key, _) in changes) onChanged?.invoke(key)
        return true
    }
}
