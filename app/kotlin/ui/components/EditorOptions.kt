package ui.components

import ui.settings.SettingsDivider
import android.content.Context
import androidx.compose.runtime.Composable
import app.resources.R
import audio.midi.MidiManager
import storage.NativeFileIndex
import ui.settings.SettingChoice
import ui.uiStr

@Composable
internal fun EditorStartupChoice(mode: Int, onChanged: (Int) -> Unit) {
    val entries = listOf(
        uiStr(R.string.ui_load_all_services),
        uiStr(R.string.ui_load_essential_services),
        uiStr(R.string.ui_stop_all_services)
    )
    SettingChoice(uiStr(R.string.ui_startup_selection), entries[mode.coerceIn(entries.indices)], entries) {
        onChanged(entries.indexOf(it).coerceAtLeast(0))
    }
}

internal fun loadEditorSoundFonts(context: Context): List<String> {
    val result = linkedSetOf(uiStr(R.string.disabled), MidiManager.DEFAULT_SF2_FILE)
    NativeFileIndex.regular(MidiManager.getSoundFontDir(context))
        ?.sortedBy { it.name.lowercase() }
        ?.forEach { result.add(it.name) }
    return result.toList()
}

internal val editorComponentRows = listOf(
    "direct3d" to R.string.direct3d,
    "directsound" to R.string.directsound,
    "directmusic" to R.string.directmusic,
    "directshow" to R.string.directshow,
    "directplay" to R.string.directplay,
    "xaudio" to R.string.xaudio,
    "vcrun2010" to R.string.vcrun2010
)

internal fun parseEditorComponents(raw: String): Map<String, Int> {
    val result = mutableMapOf<String, Int>()
    raw.split(',').forEach { token ->
        val split = token.indexOf('=')
        if (split > 0) result[token.substring(0, split)] = token.substring(split + 1).toIntOrNull()?.coerceIn(0, 1) ?: 0
    }
    editorComponentRows.forEach { (key, _) -> result.putIfAbsent(key, 0) }
    return result
}

@Composable
internal fun EditorComponentChoices(values: Map<String, Int>, onChange: (String, Int) -> Unit) {
    val entries = listOf(uiStr(R.string.ui_builtin_wine), uiStr(R.string.ui_native_windows))
    editorComponentRows.forEachIndexed { index, (key, label) ->
        val selected = entries[(values[key] ?: 0).coerceIn(entries.indices)]
        SettingChoice(uiStr(label), selected, entries) {
            onChange(key, entries.indexOf(it).coerceAtLeast(0))
        }
        if (index != editorComponentRows.lastIndex) SettingsDivider()
    }
}
