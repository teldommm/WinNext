package steam

import app.resources.R
import ui.uiStr

internal fun steamSortLabel(key: String): String = uiStr(when (key) {
    "Recent" -> R.string.steam_ui_recent
    "Playtime" -> R.string.steam_ui_sort_playtime
    else -> R.string.steam_ui_name
})
