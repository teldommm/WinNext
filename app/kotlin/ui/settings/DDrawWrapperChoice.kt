package ui.settings

import androidx.compose.runtime.Composable
import app.resources.R
import components.content.D7VKManager
import ui.uiStr

@Composable
internal fun DDrawWrapperChoice(selected: String, catalog: SettingsCatalog?, onSelected: (String) -> Unit) {
    val entries = catalog?.ddrawEntries.orEmpty().ifEmpty {
        D7VKManager.getWrapperEntries().associateWith(D7VKManager::getWrapperLabel)
    }.let { if (selected.isNotBlank() && selected !in it) it + (selected to D7VKManager.getWrapperLabel(selected)) else it }
    SettingMappedChoice(uiStr(R.string.ui_ddraw_wrapper), selected, entries, onSelected)
}
