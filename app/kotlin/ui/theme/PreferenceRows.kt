package ui.theme

import ui.uiStr
import app.resources.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun PreferenceValue(
    title: String,
    value: String? = null,
    indicator: ImageVector? = null,
    onClick: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val content: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (ThemeManager.compact) 48.dp else 54.dp)
                .padding(horizontal = 14.dp, vertical = if (ThemeManager.compact) 6.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BoxWithConstraints(Modifier.weight(1f)) {
                if (value.isNullOrEmpty()) {
                    Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                } else if (maxWidth < 300.dp || LocalDensity.current.fontScale > 1.2f) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                        Text(value, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                } else {
                    val limit = maxWidth * .46f
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                        Text(value, Modifier.widthIn(max = limit), style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.End, color = colors.onSurfaceVariant)
                    }
                }
            }
            if (indicator != null) Icon(indicator, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
        }
    }
    if (onClick == null) content()
    else Surface(onClick = onClick, color = Color.Transparent, content = content)
}

@Composable
internal fun PreferenceToggle(
    title: String,
    checked: Boolean,
    enabled: Boolean = true,
    subtitle: String? = null,
    icon: ImageVector? = null,
    onChanged: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChanged)
            .heightIn(min = if (ThemeManager.compact) 48.dp else 54.dp)
            .padding(horizontal = 14.dp, vertical = if (ThemeManager.compact) 4.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) PreferenceIcon(icon)
        Column(Modifier.weight(1f).alpha(if (enabled) 1f else .45f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked, onCheckedChange = null, enabled = enabled, colors = accentSwitchColors())
    }
}

@Composable
internal fun PreferencePercent(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onFinished: (() -> Unit)? = null,
    icon: ImageVector? = null
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = if (ThemeManager.compact) 4.dp else 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (icon != null) PreferenceIcon(icon)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(uiStr(R.string.ui_percent_value, value.roundToInt()), color = controlAccentColor(), style = MaterialTheme.typography.bodyMedium.tabularNumbers())
        }
        Slider(
            value = value, valueRange = range, colors = accentSliderColors(),
            modifier = Modifier.fillMaxWidth().padding(start = if (icon == null) 0.dp else 44.dp)
                .semantics { contentDescription = title },
            onValueChange = onChange, onValueChangeFinished = onFinished
        )
    }
}
