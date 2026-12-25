package ui.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun AppearanceControls() {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ThemeChoices(ThemeManager.currentTheme(), { ThemeManager.setTheme(context, it) })
        AccentPicker()
        PreferenceGroup {
            PreferenceToggle("Compact rows", ThemeManager.compact) { ThemeManager.setCompact(context, it) }
            PreferenceDivider(withIcon = false)
            PreferenceToggle("Reduce motion", ThemeManager.reducedMotion) { ThemeManager.setReducedMotion(context, it) }
        }
    }
}

@Composable
private fun AccentPicker() {
    val context = LocalContext.current
    val theme = ThemeManager.currentTheme()
    val accent = ThemeManager.accent
    PreferenceGroup {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = rowDp(14, 8))) {
            Text("Accent color", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(accent.name, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 8.dp, vertical = rowDp(10, 4))) {
            Accent.entries.forEach { option ->
                val selected = option == accent
                val color = option.color(theme)
                val progress by animateFloatAsState(
                    targetValue = if (selected) 1f else 0f,
                    animationSpec = if (selected) WinZMotion.enter() else WinZMotion.exit(),
                    label = "accentSelection"
                )
                val interaction = remember { MutableInteractionSource() }
                // The whole cell handles taps. Only the square around the swatch shows feedback.
                Box(
                    modifier = Modifier.weight(1f).height(48.dp)
                        .semantics { contentDescription = option.name }
                        .selectable(
                            selected = selected,
                            interactionSource = interaction,
                            indication = null,
                            role = Role.RadioButton
                        ) {
                            if (!selected) ThemeManager.setAccent(context, option)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(
                        Modifier.size(48.dp)
                            .clip(WinZShapes.Medium)
                            .indication(interaction, LocalIndication.current)
                    ) {
                        val unit = minOf(1.dp.toPx(), size.minDimension / 48f)
                        val t = progress
                        drawCircle(color, radius = (17f - 3f * t) * unit)
                        if (t > 0f) {
                            drawCircle(
                                color = color,
                                radius = (16f + 3f * t) * unit,
                                alpha = t,
                                style = Stroke(width = 2f * unit)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeChoices(
    selected: ThemeType,
    onSelected: (ThemeType) -> Unit,
    modifier: Modifier = Modifier
) {
    val pill = rememberSlidingPillState()
    val themes = ThemeType.entries
    val colors = MaterialTheme.colorScheme
    SlidingPillHost(
        state = pill,
        selectedKey = selected,
        color = translucentControlFill(),
        cornerRadius = 14.dp,
        modifier = modifier.selectableGroup().drawBehind {
            // Draw row backgrounds below the moving highlight so it also crosses the gaps.
            val stroke = .5.dp.toPx()
            val inset = Offset(stroke / 2f, stroke / 2f)
            for (theme in themes) {
                val bounds = pill.rectOf(theme) ?: continue
                val radius = WinZShapes.Medium.topStart.toPx(bounds.size, this)
                drawRoundRect(colors.surface, bounds.topLeft, bounds.size, CornerRadius(radius))
                drawRoundRect(
                    color = colors.outlineVariant,
                    topLeft = bounds.topLeft + inset,
                    size = Size(bounds.width - stroke, bounds.height - stroke),
                    cornerRadius = CornerRadius((radius - stroke / 2f).coerceAtLeast(0f)),
                    style = Stroke(stroke)
                )
            }
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(rowDp(9, 5))) {
            for (theme in themes) {
                ThemeChoiceRow(
                    theme = theme,
                    selected = theme == selected,
                    modifier = Modifier.slidingPillTarget(pill, theme),
                    onClick = { onSelected(theme) }
                )
            }
        }
    }
}

@Composable
private fun ThemeChoiceRow(
    theme: ThemeType,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val preview = winLiteThemePreview(theme)
    val accent = controlAccentColor()
    val checkAlpha = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = WinZMotion.standard(WinZMotion.DurationSelectionTint),
        label = "themeChoiceCheck"
    )
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = WinZShapes.Medium,
        color = Color.Transparent,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp
    ) {
        Row(
            modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = rowDp(12, 6)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ThemePreview(preview)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(theme.displayName, style = MaterialTheme.typography.bodyLarge, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal)
                Text(
                    theme.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                TablerIcons.Check,
                contentDescription = null,
                modifier = Modifier.size(22.dp).graphicsLayer { alpha = checkAlpha.value },
                tint = accent
            )
        }
    }
}

@Composable
private fun ThemePreview(colors: ThemePreviewColors) {
    Surface(
        modifier = Modifier.size(48.dp),
        shape = WinZShapes.Medium,
        color = colors.background,
        border = BorderStroke(1.dp, colors.outline)
    ) {
        Box(Modifier.padding(8.dp)) {
            // Inner "surface" swatch. The real colorScheme.surface is ~90% translucent and almost
            // equal to the background in every theme (AMOLED: #050505 on #000), so it used to
            // vanish into the tile. It now uses an opaque, clearly lighter/darker tone plus its
            // own outline so it stays readable in White, Dark and AMOLED.
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .size(17.dp)
                    .background(colors.surface, WinZShapes.ExtraSmall)
                    .border(1.dp, colors.outline, WinZShapes.ExtraSmall)
            )
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(14.dp)
                    .background(colors.accent, CircleShape)
                    .border(1.dp, colors.outline, CircleShape)
            )
        }
    }
}

internal data class ThemePreviewColors(
    val background: Color,
    val surface: Color,
    val accent: Color,
    val outline: Color
)

internal fun winLiteThemePreview(theme: ThemeType): ThemePreviewColors {
    val scheme = winLiteColorScheme(theme)
    return ThemePreviewColors(
        background = scheme.background,
        surface = scheme.surfaceContainerHighest,
        accent = scheme.primary,
        outline = scheme.outline
    )
}
