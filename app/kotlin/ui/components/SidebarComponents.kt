package ui.components

import ui.theme.keepInViewWhen
import ui.theme.shortWindow
import androidx.compose.ui.platform.LocalDensity

import ui.theme.rowDp
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ui.theme.TablerIcons
import ui.theme.accentSliderColors
import ui.theme.accentSwitchColors
import ui.theme.controlAccentColor
import ui.theme.destructiveColor
import ui.theme.hairlineColor
import ui.theme.sidebarCardFillColor

@Composable
private fun compactSidebar() = LocalIngameSidebar.current && shortWindow()

internal object SidebarDimens {
    val CardGap @Composable get() = if (compactSidebar()) 4.dp else rowDp(7, 3)          // vertical gap between cards/rows in a panel
    val TitleGap @Composable get() = if (compactSidebar()) 4.dp else 14.dp         // gap under the panel title
    val CardPaddingH @Composable get() = if (shortWindow()) 9.dp else 14.dp
    val CardPaddingV @Composable get() = if (compactSidebar()) 4.dp else rowDp(7, 3)
    val StandaloneRowHeight = 48.dp // action rows, standalone toggles, and dropdown cards
    val InlineRowHeight = 44.dp     // toggle rows inside a PanelCard
    val FieldHeight = 44.dp
}

// Radii map 1:1 onto AppShapes (small 10 / medium 14 / large 18 / extraLarge 22),
// so the sidebar no longer mixes in one-off 13/15dp values.
@Composable internal fun sidebarCardShape() = MaterialTheme.shapes.large
@Composable internal fun sidebarMenuShape() = MaterialTheme.shapes.medium
@Composable internal fun sidebarFieldShape() = MaterialTheme.shapes.small

internal object SidebarText {
    @Composable fun title(): TextStyle =
        MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)

    @Composable fun section(): TextStyle = MaterialTheme.typography.titleMedium

    @Composable fun row(): TextStyle = MaterialTheme.typography.bodyLarge

    @Composable fun value(): TextStyle =
        MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)

    @Composable fun caption(): TextStyle =
        MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp)

    @Composable fun small(): TextStyle =
        MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 16.sp)
}

// ---------- Building blocks ----------

@Composable
internal fun SidebarPanelTitle(text: String) {
    Text(
        text = text,
        style = SidebarText.title(),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
    Spacer(Modifier.height(SidebarDimens.TitleGap))
}

@Composable
internal fun SidebarSectionTitle(text: String) {
    Text(text = text, style = SidebarText.section(), color = MaterialTheme.colorScheme.onSurface)
}

@Composable
internal fun SidebarCaption(text: String) {
    Text(text = text, style = SidebarText.caption(), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun SidebarGap() {
    Spacer(Modifier.height(SidebarDimens.CardGap))
}

// Video settings share these controls with the full-screen editor.
internal val LocalIngameSidebar = staticCompositionLocalOf { false }

@Composable
private fun sidebarOutlineColor() = hairlineColor().let { color ->
    if (LocalIngameSidebar.current) color.copy(alpha = color.alpha * .75f) else color
}

@Composable
internal fun Modifier.sidebarCardSurface(): Modifier {
    val shape = sidebarCardShape()
    return this
        .clip(shape)
        .background(if (LocalIngameSidebar.current) MaterialTheme.colorScheme.surface.copy(alpha = .95f) else sidebarCardFillColor())
        .border(BorderStroke(1.dp, sidebarOutlineColor()), shape)
}

@Composable
internal fun SidebarCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .sidebarCardSurface()
            .padding(horizontal = SidebarDimens.CardPaddingH, vertical = SidebarDimens.CardPaddingV),
        content = content
    )
}

// accent = the panel's primary action (Save Preset, + New Task) — bold accent label.
// Everything else (Reset HUD, Show Keyboard, PiP…) is a plain onSurface label.
@Composable
internal fun SidebarActionRow(
    label: String,
    accent: Boolean = false,
    showChevron: Boolean = false,
    onClick: () -> Unit
) {
    val compact = compactSidebar()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (compact) Modifier.heightIn(min = SidebarDimens.StandaloneRowHeight)
                else Modifier.height(SidebarDimens.StandaloneRowHeight))
            .sidebarCardSurface()
            .clickable(onClick = onClick)
            .padding(horizontal = SidebarDimens.CardPaddingH),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = if (accent) SidebarText.row().copy(fontWeight = FontWeight.SemiBold) else SidebarText.row(),
            color = if (accent) controlAccentColor() else MaterialTheme.colorScheme.onSurface,
            maxLines = if (compact) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (showChevron) Modifier.weight(1f) else Modifier
        )
        if (showChevron) {
            Icon(TablerIcons.ChevronRight, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// Toggle row that lives inside a SidebarCard next to other rows.
@Composable
internal fun SidebarInlineToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    labelStyle: TextStyle = SidebarText.row()
) {
    val rippleInset = SidebarDimens.CardPaddingH / 2
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SidebarDimens.InlineRowHeight)
            // Extend the ripple into the card padding while keeping the label and switch aligned.
            .layout { measurable, constraints ->
                val extra = rippleInset.roundToPx()
                val row = measurable.measure(constraints.offset(horizontal = 2 * extra))
                layout(row.width - 2 * extra, row.height) { row.placeRelative(-extra, 0) }
            }
            .clip(sidebarFieldShape())
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = rippleInset),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            style = labelStyle,
            color = MaterialTheme.colorScheme.onSurface
        )
        Switch(checked = checked, onCheckedChange = null, colors = accentSwitchColors())
    }
}

// Toggle that stands on its own — same 52dp footprint as SidebarActionRow so a column
// mixing actions and toggles (Screen, Input mouse rows, Enable HUD) lines up.
@Composable
internal fun SidebarToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    val compact = compactSidebar()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (compact) Modifier.heightIn(min = SidebarDimens.StandaloneRowHeight)
                else Modifier.height(SidebarDimens.StandaloneRowHeight))
            .sidebarCardSurface()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(start = SidebarDimens.CardPaddingH, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            style = SidebarText.row(),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
            maxLines = if (compact) 2 else 1,
            overflow = TextOverflow.Ellipsis
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = accentSwitchColors()
        )
    }
}

// Label and accented value above the slider. onValueChangeFinished is optional
// so both "live" sliders (HUD size) and "commit on release" ones (FPS limit) fit.
@Composable
internal fun SidebarSlider(
    label: String,
    valueText: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val accent = controlAccentColor()
    if (compactSidebar() && LocalDensity.current.fontScale <= 1.3f) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SidebarCaption(label)
                Text(valueText, style = SidebarText.value(), color = accent)
            }
            Slider(value = value, onValueChange = onValueChange, modifier = Modifier.weight(1.3f),
                onValueChangeFinished = onValueChangeFinished, valueRange = valueRange,
                colors = accentSliderColors())
        }
        return
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = SidebarText.value(),
            color = if (LocalIngameSidebar.current) MaterialTheme.colorScheme.onSurface else accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(text = valueText, style = SidebarText.value(), color = accent)
    }
    Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = valueRange,
        colors = accentSliderColors()
    )
}

// ---------- Menus ----------

// Same container as every other menu in the app (medium radius, surface fill).
@Composable
internal fun SidebarMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier.widthIn(min = 160.dp, max = 300.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.heightIn(max = 360.dp),
        // Opens just below its anchor with a small gap instead of touching it.
        offset = DpOffset(0.dp, 4.dp),
        shape = sidebarMenuShape(),
        containerColor = MaterialTheme.colorScheme.surface,
        content = content
    )
}

// App-wide choice-list item style (see CompactDropdown / OrientationToggleMenuItem):
// selected = accent SemiBold text + trailing accent checkmark.
@Composable
internal fun SidebarChoiceItem(label: String, selected: Boolean, onClick: () -> Unit) {
    val accent = controlAccentColor()
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            )
        },
        modifier = Modifier.keepInViewWhen(selected),
        trailingIcon = { if (selected) Icon(TablerIcons.Check, contentDescription = null, tint = accent) },
        onClick = onClick
    )
}

// Plain action item (Task Manager's per-process menu). destructive = red text + icon.
@Composable
internal fun SidebarActionItem(
    label: String,
    leadingIcon: (@Composable () -> Unit)? = null,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (destructive) destructiveColor() else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
        text = { Text(text = label, color = tint) },
        leadingIcon = leadingIcon,
        onClick = onClick
    )
}

// Full-width picker field: current value + arrow, opens the shared choice menu.
// Optional caption sits above it (stacked layout, see width budget note at the top).
@Composable
internal fun SidebarDropdownField(
    caption: String?,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    outlined: Boolean = true
) {
    val shape = sidebarFieldShape()
    val compact = compactSidebar()
    Column(modifier = modifier.fillMaxWidth()) {
        if (!compact && caption != null) {
            SidebarCaption(caption)
            Spacer(Modifier.height(6.dp))
        }
        SidebarDropdown(
            options = options,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            anchorModifier = Modifier
                .heightIn(min = if (outlined && !compact) SidebarDimens.FieldHeight else 48.dp)
                .clip(shape)
                .then(
                    if (outlined) Modifier.background(MaterialTheme.colorScheme.surface)
                        .border(BorderStroke(1.dp, sidebarOutlineColor()), shape)
                    else Modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = .055f))
                ),
            anchorCaption = if (compact) caption else null,
            anchorPadding = PaddingValues(start = 12.dp, end = 8.dp)
        )
    }
}

@Composable
internal fun SidebarDropdownCard(
    caption: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    SidebarDropdown(
        options = options,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        anchorModifier = Modifier
            .heightIn(min = SidebarDimens.StandaloneRowHeight)
            .sidebarCardSurface(),
        anchorPadding = PaddingValues(
            start = SidebarDimens.CardPaddingH, end = 8.dp, top = 4.dp, bottom = 4.dp
        ),
        anchorCaption = caption
    )
}

@Composable
private fun SidebarDropdown(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    anchorModifier: Modifier,
    anchorPadding: PaddingValues,
    anchorCaption: String? = null
) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(anchorModifier)
                .clickable { expanded = true }
                .padding(anchorPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                if (anchorCaption != null) SidebarCaption(anchorCaption)
                Text(
                    text = options.getOrElse(selectedIndex) { options.firstOrNull().orEmpty() },
                    style = SidebarText.row(),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = TablerIcons.ChevronDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        SidebarMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEachIndexed { index, label ->
                SidebarChoiceItem(label = label, selected = index == selectedIndex) {
                    expanded = false
                    if (index != selectedIndex) onSelect(index)
                }
            }
        }
    }
}
