package input

import android.content.Context
import androidx.preference.PreferenceManager

/** App-wide input defaults. The selected editor profile is independent of launch assignments. */
internal class InputPreferences(context: Context) {
    private val store = PreferenceManager.getDefaultSharedPreferences(context)
    var speed: Int
        get() = store.getInt(InputDefaults.SPEED, 100).coerceIn(10, 200)
        set(value) { store.edit().putInt(InputDefaults.SPEED, value.coerceIn(10, 200)).apply() }
    var opacity: Int
        get() = store.getInt("controlsOpacity", 85).coerceIn(0, 100)
        set(value) { store.edit().putInt("controlsOpacity", value.coerceIn(0, 100)).apply() }
    val capture get() = store.getBoolean(CAPTURE, true)
    var editorProfile: Int
        get() = store.getInt("editorProfileId", 0)
        set(value) { store.edit().putInt("editorProfileId", value).apply() }

    fun resolve(container: (String) -> String, game: (String) -> String): InputDefaults =
        InputDefaults.resolve(speed, opacity, capture, container, game)

    companion object {
        const val CAPTURE = "cursorLock"
    }
}
