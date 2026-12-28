package ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    equalWidth: Boolean = false,
    style: TabStyle = TabStyle.Underline,
    compact: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    labelStyle: TextStyle = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleSmall,
    onSelect: (T) -> Unit
) {
    val indicator = rememberSlidingPillState()
    val vertical = style == TabStyle.Sidebar
    val underline = !vertical
    val accent = controlAccentColor()
    val group = if (vertical || equalWidth) modifier.fillMaxWidth()
        else modifier.horizontalScroll(rememberScrollState())
    SlidingPillHost(
        indicator, selected,
        color = if (underline) accent else MaterialTheme.colorScheme.surfaceVariant,
        cornerRadius = if (underline) 2.dp else 14.dp,
        modifier = group.padding(contentPadding).selectableGroup(),
        markerColor = if (vertical) accent else Color.Unspecified
    ) {
        if (vertical) {
            Column(Modifier.fillMaxWidth()) {
                tabs.forEach { tab ->
                    TabLabel(tab, indicator, selected == tab.key, compact, labelStyle, style, Modifier.fillMaxWidth()) { onSelect(tab.key) }
                }
            }
        } else {
            Row(if (equalWidth) Modifier.fillMaxWidth() else Modifier, verticalAlignment = Alignment.CenterVertically) {
                tabs.forEach { tab ->
                    val cell = when {
                        equalWidth -> Modifier.weight(1f)
                        style == TabStyle.SpacedUnderline -> Modifier
                        else -> Modifier.padding(horizontal = 4.dp)
                    }
                    TabLabel(tab, indicator, selected == tab.key, compact, labelStyle, style, cell) { onSelect(tab.key) }
                }
            }
        }
    }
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
    val target = if (style != TabStyle.Sidebar) modifier else modifier.slidingPillTarget(indicator, tab.key)
    val padding = when {
        style == TabStyle.Sidebar -> if (shortWindow()) 10.dp else 18.dp
        style == TabStyle.SpacedUnderline -> if (narrowWindow()) 9.dp else 16.dp
        compact -> 1.dp
        else -> 8.dp
    }
    Row(
        target.keepInViewWhen(active)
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
            Modifier.heightIn(min = if (compact) 44.dp else 48.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(Modifier.padding(vertical = rowDp(12, 6)), verticalAlignment = Alignment.CenterVertically) {
                Text(tab.label, color = tint,
                    style = labelStyle,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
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
