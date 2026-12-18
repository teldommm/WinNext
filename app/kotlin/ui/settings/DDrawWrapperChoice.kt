package com.winlite.ui.settings

import com.winlite.R
import com.winlite.ui.uiStr
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.winlite.components.content.D7VKManager

@Composable
internal fun DDrawWrapperChoice(selected: String, onSelected: (String) -> Unit) {
    val context = LocalContext.current
    val entries = remember(context) {
        D7VKManager.getWrapperEntries(context).associateWith(D7VKManager::getWrapperLabel)
    }
    SettingMappedChoice(uiStr(R.string.ui_ddraw_wrapper), selected, entries, onSelected)
}
