package ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

@Composable
internal fun panelEdge(): BorderStroke {
    val ink = MaterialTheme.colorScheme.onSurface
    return BorderStroke(.65.dp, Brush.verticalGradient(listOf(
        ink.copy(alpha = .12f), ink.copy(alpha = .06f), ink.copy(alpha = .035f)
    )))
}

@Composable
internal fun preferenceEdge() = BorderStroke(.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = .055f))

@Composable
internal fun PreferenceGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = WinZShapes.Large,
        color = MaterialTheme.colorScheme.surface,
        border = preferenceEdge()
    ) { Column(content = content) }
}

@Composable
internal fun PreferenceIcon(icon: ImageVector) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.size(32.dp), shape = WinZShapes.Small, color = colors.onSurface.copy(alpha = .07f)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(19.dp), tint = colors.onSurface.copy(alpha = .82f))
        }
    }
}

@Composable
internal fun PreferenceDivider(withIcon: Boolean = true) {
    HorizontalDivider(
        Modifier.padding(start = if (withIcon) 58.dp else 14.dp, end = 14.dp),
        thickness = .5.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .055f)
    )
}
