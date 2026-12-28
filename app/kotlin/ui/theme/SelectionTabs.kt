package ui.theme

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

internal enum class TabStyle { Underline, SpacedUnderline, Sidebar }

internal data class SelectionTab<T : Any>(
    val key: T,
    val label: String,
    val count: Int? = null,
    val enabled: Boolean = true,
    val icon: ImageVector? = null
)

@Composable
internal fun <T : Any> SelectionTabs(
    tabs: List<SelectionTab<T>>,
    selected: T,
    modifier: Modifier = Modifier,
    style: TabStyle = TabStyle.Underline,
    compact: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    labelStyle: TextStyle = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleSmall,
    expandTabs: Boolean = true,
    onSelect: (T) -> Unit
) {
    if (style == TabStyle.Sidebar) {
        val indicator = rememberSlidingPillState()
        SlidingPillHost(indicator, selected, MaterialTheme.colorScheme.surfaceVariant, 14.dp,
            modifier.fillMaxWidth().padding(contentPadding).selectableGroup(), markerColor = controlAccentColor()) {
            Column(Modifier.fillMaxWidth()) {
                tabs.forEach { tab ->
                    TabLabel(tab, indicator, selected == tab.key, compact, labelStyle, style, Modifier.fillMaxWidth()) { onSelect(tab.key) }
                }
            }
        }
        return
    }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val countStyle = MaterialTheme.typography.labelMedium
    AdaptiveTabRow(
        tabs.map { it.key }, selected, tabs.map { it.label }, labelStyle, modifier.padding(contentPadding),
        padding = tabPadding(style, compact),
        expandTabs = expandTabs,
        extraWidth = { index ->
            val tab = tabs[index]
            val count = tab.count?.let {
                with(density) { measurer.measure(it.toString(), countStyle).size.width.toDp() } + 6.dp
            } ?: 0.dp
            count + if (tab.icon == null) 0.dp else 24.dp
        }
    ) { index, cell, indicator ->
        val tab = tabs[index]
        TabLabel(tab, indicator, selected == tab.key, compact, labelStyle, style, cell) { onSelect(tab.key) }
    }
}

@Composable
private fun tabPadding(style: TabStyle, compact: Boolean) = when {
    style == TabStyle.Sidebar -> if (shortWindow()) 10.dp else 18.dp
    style == TabStyle.SpacedUnderline -> if (narrowWindow()) 9.dp else 16.dp
    compact -> 4.dp
    else -> 10.dp
}

@Composable
private fun TabLabel(
    tab: SelectionTab<*>,
    indicator: SlidingPillState,
    active: Boolean,
    compact: Boolean,
    labelStyle: TextStyle,
    style: TabStyle,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val tint by animateColorAsState(
        when {
            !tab.enabled -> colors.onSurfaceVariant.copy(alpha = .5f)
            active -> colors.onSurface
            else -> colors.onSurfaceVariant
        },
        tween(WinZMotion.DurationSelectionTint), label = "tabLabel"
    )
    val target = if (style != TabStyle.Sidebar) modifier else modifier.slidingPillTarget(indicator, tab.key).keepInViewWhen(active)
    val padding = tabPadding(style, compact)
    Row(
        target
            .clip(WinZShapes.Medium)
            .selectable(active, enabled = tab.enabled, role = Role.Tab, onClick = onClick)
            .padding(horizontal = padding),
        horizontalArrangement = if (style == TabStyle.Sidebar) Arrangement.Start else Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        tab.icon?.let {
            Icon(it, contentDescription = null, modifier = Modifier.size(if (style == TabStyle.Sidebar) 20.dp else 16.dp), tint = tint)
            Spacer(Modifier.width(8.dp))
        }
        // Measure the indicator in the label box, excluding the leading icon and its gap.
        Box(
            Modifier.heightIn(min = 48.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(Modifier.padding(vertical = rowDp(12, 6)), verticalAlignment = Alignment.CenterVertically) {
                Text(tab.label, color = tint,
                    style = labelStyle,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    textAlign = if (style == TabStyle.Sidebar) TextAlign.Start else TextAlign.Center)
                tab.count?.let {
                    Text(it.toString(), Modifier.padding(start = 6.dp), color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
            if (style != TabStyle.Sidebar) {
                Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)
                    .size(20.dp, 3.dp).slidingPillTarget(indicator, tab.key))
            }
        }
    }
}
