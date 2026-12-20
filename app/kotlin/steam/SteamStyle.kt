package steam

import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.session.sidebar.SidebarChoiceItem
import ui.theme.DialogSystemBarsPolicy
import ui.theme.TablerIcons
import ui.theme.ThemedDialog
import ui.theme.ThemedDialogActionRow
import ui.theme.WinZProgressBar
import ui.theme.WinZShapes
import ui.theme.WinZTheme
import ui.theme.accentSwitchColors
import ui.theme.controlAccentColor
import ui.theme.destructiveColor
import ui.theme.dividerColor
import ui.theme.hairlineColor
import ui.uiStr

// Steam screens use WinLite's own look and nothing of their own: the WinZ theme (black / white /
// AMOLED), its shapes and the same card, row, header and control treatment as Settings.

@Composable internal fun StoreTheme(content: @Composable () -> Unit) = WinZTheme(content)

@Composable internal fun Modifier.storeBackground(): Modifier = background(MaterialTheme.colorScheme.background)

/** Bordered card, the same surface as Settings' group cards and navigation rows. */
@Composable internal fun SteamCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    shape: androidx.compose.ui.graphics.Shape = WinZShapes.Medium,
    content: @Composable ColumnScope.() -> Unit
) {
    if (onClick != null) {
        Surface(onClick = onClick, modifier = modifier, shape = shape, color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, hairlineColor())) { Column(content = content) }
    } else {
        Surface(modifier = modifier, shape = shape, color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, hairlineColor())) { Column(content = content) }
    }
}

@Composable internal fun StoreSection(content: @Composable ColumnScope.() -> Unit) = SteamCard(Modifier.fillMaxWidth(), content = content)

@Composable internal fun SteamDivider() = HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = dividerColor())

@Composable internal fun SteamSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier = modifier.padding(start = 3.dp, top = 16.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Tinted rounded tile holding an icon: the leading element of every settings-style row. */
@Composable internal fun SteamIconTile(icon: ImageVector, modifier: Modifier = Modifier) {
    Surface(modifier.size(38.dp), shape = WinZShapes.Small, color = MaterialTheme.colorScheme.surfaceVariant) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(21.dp)) }
    }
}

/** Row inside a [SteamCard]: icon tile, title and subtitle, optional trailing content. */
@Composable internal fun SteamRow(
    icon: ImageVector, title: String, subtitle: String? = null, enabled: Boolean = true,
    onClick: (() -> Unit)? = null, trailing: @Composable (() -> Unit)? = { Icon(TablerIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SteamIconTile(icon)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
    }
}

/** Switch row: the whole row toggles, the Switch itself is display-only (as in Settings). */
@Composable internal fun SteamToggleRow(icon: ImageVector, title: String, subtitle: String? = null, checked: Boolean, enabled: Boolean = true, onChecked: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChecked)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SteamIconTile(icon)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled, colors = accentSwitchColors())
    }
}

/** Header of a pushed screen: back arrow, title/subtitle and trailing actions. */
@Composable internal fun SteamTopBar(title: String, subtitle: String? = null, onBack: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(TablerIcons.ArrowLeft, uiStr(R.string.steam_ui_back)) }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

/** Progress bar that glides to its new value instead of stepping. */
@Composable internal fun SteamProgress(progress: Float, modifier: Modifier = Modifier) {
    WinZProgressBar(progress, modifier)
}

@Composable internal fun steamButtonColors() = ButtonDefaults.buttonColors(containerColor = controlAccentColor(), contentColor = MaterialTheme.colorScheme.onPrimary)

@Composable internal fun steamDestructiveColors() = ButtonDefaults.buttonColors(containerColor = destructiveColor(), contentColor = Color.White)

@Composable
internal fun SteamDialogButtons(single: Boolean = false, content: @Composable (Modifier) -> Unit) =
    ThemedDialogActionRow(single, content)

@Composable private fun steamSecondaryColors() =
    ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface)

/** Cancel / back / close: the outlined button every WinLite dialog uses for the non-primary action. */
@Composable internal fun SteamSecondaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) =
    OutlinedButton(onClick = onClick, modifier = modifier, enabled = enabled, colors = steamSecondaryColors(), border = BorderStroke(1.dp, hairlineColor())) {
        icon?.let { Icon(it, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }

/** The confirming action: accent fill, or the destructive red for removals. */
@Composable internal fun SteamPrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, destructive: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit) =
    Button(onClick = onClick, modifier = modifier, enabled = enabled, colors = if (destructive) steamDestructiveColors() else steamButtonColors()) {
        icon?.let { Icon(it, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }

/** In-page primary action (Play / Download / Resume): accent fill, contrasting content, WinLite's 14dp button radius. */
@Composable internal fun SteamAccentButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, height: Dp = 48.dp, onClick: () -> Unit) =
    Button(onClick = onClick, modifier = modifier.heightIn(min = height), enabled = enabled, shape = WinZShapes.Medium, colors = steamButtonColors()) {
        icon?.let { Icon(it, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

/** Outlined in-page action on the theme surface (Pause, Cancel download, ...), 14dp radius like [SteamAccentButton]. */
@Composable internal fun SteamOutlineButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) =
    OutlinedButton(onClick = onClick, modifier = modifier, enabled = enabled, shape = WinZShapes.Medium, colors = steamSecondaryColors(), border = BorderStroke(1.dp, hairlineColor())) {
        icon?.let { Icon(it, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

/** Field-like button that opens a choice menu: current value plus a chevron (branch, language, container, exe...). */
@Composable internal fun SteamDropdownButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, maxLines: Int = 1, onClick: () -> Unit) =
    OutlinedButton(onClick = onClick, modifier = modifier, enabled = enabled, shape = WinZShapes.Medium, colors = steamSecondaryColors(),
        border = BorderStroke(1.dp, hairlineColor()), contentPadding = PaddingValues(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp)) {
        Text(text, Modifier.weight(1f, fill = false), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(6.dp))
        Icon(TablerIcons.ChevronDown, null, Modifier.size(18.dp))
    }

/** Dropdown menu container every WinLite menu uses: 14dp radius, themed (translucent) surface fill. */
@Composable internal fun SteamMenu(expanded: Boolean, onDismiss: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, modifier = modifier, shape = WinZShapes.Medium, containerColor = MaterialTheme.colorScheme.surface, content = content)

/** Choice-list item of WinLite's menus: selected = accent semibold text with a trailing accent check. */
@Composable internal fun SteamChoiceItem(label: String, selected: Boolean, onClick: () -> Unit) = SidebarChoiceItem(label, selected, onClick)

/** Compact search field of WinLite's Library header (44dp, surface fill, hairline outline, clear button). */
@Composable internal fun SteamSearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    val shape = WinZShapes.Medium
    androidx.compose.foundation.text.BasicTextField(
        value = query, onValueChange = onQueryChange, singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(controlAccentColor()),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
        modifier = modifier.focusRequester(focusRequester),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().height(44.dp).clip(shape).background(MaterialTheme.colorScheme.surface)
                    .border(BorderStroke(1.dp, hairlineColor()), shape).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(TablerIcons.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    if (query.isEmpty()) Text(uiStr(R.string.steam_ui_search_games), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    inner()
                }
                if (query.isNotEmpty()) Box(
                    Modifier.offset(x = 8.dp).size(width = 36.dp, height = 44.dp).clip(WinZShapes.Small).clickable { onQueryChange("") },
                    contentAlignment = Alignment.Center
                ) { Icon(TablerIcons.X, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    )
}

/**
 * Fade + grow-in / fade + shrink-out of a block that appears once its data has arrived (store text, version and
 * language pickers, ...), so late content eases in instead of shoving everything below it. A block that is
 * already visible on the first frame (data came from the cache) is shown as is, without an animation.
 */
@Composable internal fun SteamReveal(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val state = remember { MutableTransitionState(visible) }
    state.targetState = visible
    AnimatedVisibility(
        visibleState = state, modifier = modifier,
        enter = fadeIn(tween(240, easing = FastOutSlowInEasing)) + expandVertically(tween(240, easing = FastOutSlowInEasing)),
        exit = fadeOut(tween(140)) + shrinkVertically(tween(160, easing = FastOutSlowInEasing))
    ) { content() }
}

/**
 * WinLite's dialog shell on the app's system-bar policy: a Compose Dialog is a window of its own and does not inherit the
 * activity's immersive state, so in landscape opening it brought the status bar back and shoved the layout (the same
 * thing the sheets did). Every Steam dialog goes through this.
 */
@Composable internal fun SteamDialog(onDismissRequest: () -> Unit, modifier: Modifier = Modifier, cardWidth: Dp? = null, content: @Composable ColumnScope.() -> Unit) =
    ThemedDialog(onDismissRequest, modifier, cardWidth) { DialogSystemBarsPolicy(); content() }
