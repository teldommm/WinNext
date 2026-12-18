package com.winlite.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import com.winlite.R
import com.winlite.audio.midi.MidiManager
import com.winlite.storage.NativeFileIndex
import com.winlite.ui.settings.SettingChoice
import com.winlite.ui.uiStr

@Composable
internal fun EditorHudModeChoice(mode: Int, onChanged: (Int) -> Unit) {
    val entries = listOf(uiStr(R.string.ui_off), uiStr(R.string.ui_classic), uiStr(R.string.ui_modern))
    SettingChoice(uiStr(R.string.ui_winlite_hud), entries.getOrElse(mode) { entries.first() }, entries) {
        onChanged(entries.indexOf(it).coerceAtLeast(0))
    }
}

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
