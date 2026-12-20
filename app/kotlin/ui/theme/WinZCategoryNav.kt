package ui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Immutable
data class CategoryNavEntry(val key: String, val label: String)

private fun CategoryNavEntry.asTab(): SelectionTab<String> {
    val icon = when (key) {
        "Launch" -> TablerIcons.PlayerPlay
        "Environment" -> TablerIcons.Server
        "Graphics" -> TablerIcons.DeviceDesktop
        "Compatibility" -> TablerIcons.Adjustments
        "Audio" -> TablerIcons.Music
        "Input" -> TablerIcons.DeviceGamepad
        "Storage" -> TablerIcons.Database
        "Variables" -> TablerIcons.Terminal
        "Advanced" -> TablerIcons.Settings
        else -> null
    }
    return SelectionTab(key, label, icon = icon)
}

@Composable
fun CategoryNavColumn(
    entries: List<CategoryNavEntry>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    SelectionTabs(entries.map { it.asTab() }, selected, modifier,
        vertical = true, onSelect = onSelect)
}

@Composable
fun CategoryNavRow(
    entries: List<CategoryNavEntry>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    SelectionTabs(entries.map { it.asTab() }, selected, modifier,
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp), onSelect = onSelect)
}

// The page that belongs to the selected category. The old page fades out quickly, the new one
// fades in a beat later while sliding a few dp in the direction of travel (down/right when the
// new category is further along the list), and the height follows. `vertical` matches the nav:
// true for the landscape side list, false for the portrait row.
//
// IMPORTANT: draw the page from the `category` this lambda receives, not from the caller's
// state — while the old page animates out it must still show the OLD category.
@Composable
fun AnimatedCategoryContent(
    target: String,
    order: List<String>,
    vertical: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (String) -> Unit
) {
    // Switching categories is an instant swap: any fade or slide here read as the list flickering.
    androidx.compose.foundation.layout.Box(modifier.fillMaxWidth()) { content(target) }
}
