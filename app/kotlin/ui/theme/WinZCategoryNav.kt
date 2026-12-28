package ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Immutable
data class CategoryNavEntry(
    val key: String,
    val label: String = key,
    val icon: ImageVector = editorCategoryIcon(key)
)

private fun editorCategoryIcon(key: String): ImageVector = when (key) {
    "General" -> TablerIcons.AdjustmentsHorizontal
    "Video" -> TablerIcons.DeviceDesktop
    "Compatibility" -> TablerIcons.Puzzle
    "Input" -> TablerIcons.DeviceGamepad2
    "Storage" -> TablerIcons.HardDrive
    "Environment" -> TablerIcons.Terminal
    "Advanced" -> TablerIcons.Settings
    else -> TablerIcons.Adjustments
}

@Composable
fun CategoryNavColumn(
    entries: List<CategoryNavEntry>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    SelectionTabs(entries.map { SelectionTab(it.key, it.label, icon = it.icon) }, selected, modifier,
        labelStyle = if (shortWindow()) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
        style = TabStyle.Sidebar, onSelect = onSelect)
}

@Composable
fun CategoryNavRow(
    entries: List<CategoryNavEntry>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = controlAccentColor()
    val labelStyle = MaterialTheme.typography.titleSmall
    val short = shortWindow()
    AdaptiveTabRow(
        entries.map { it.key }, selected, entries.map { it.label }, labelStyle,
        modifier.padding(horizontal = 8.dp, vertical = 4.dp), padding = 10.dp, minimum = 64.dp
    ) { index, cell, indicator ->
        val entry = entries[index]
        val active = entry.key == selected
        val tint by animateColorAsState(
            if (active) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            tween(WinZMotion.DurationSelectionTint), label = "categoryTint"
        )
        Column(
            modifier = cell
                .clip(WinZShapes.Medium)
                .selectable(active, role = Role.Tab) { onSelect(entry.key) }
                .heightIn(min = if (short) 48.dp else if (narrowWindow()) 58.dp else 68.dp)
                .padding(vertical = if (short) 2.dp else 5.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(entry.icon, contentDescription = null, modifier = Modifier.size(if (short) 18.dp else 22.dp), tint = tint)
            Text(
                entry.label, modifier = Modifier.padding(top = if (short) 1.dp else 3.dp, bottom = if (short) 2.dp else 5.dp),
                color = tint, style = labelStyle,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                softWrap = false, maxLines = 1
            )
            Spacer(Modifier.size(20.dp, 3.dp).slidingPillTarget(indicator, entry.key))
        }
    }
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
