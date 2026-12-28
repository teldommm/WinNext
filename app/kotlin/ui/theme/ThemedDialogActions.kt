package ui.theme

import androidx.compose.foundation.layout.PaddingValues

import androidx.compose.ui.text.font.FontWeight
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.uiStr

internal enum class DialogButtonTone { Neutral, Accent, Destructive }

@Composable
internal fun actionPadding(): PaddingValues =
    if (narrowWindow() || shortWindow()) PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    else ButtonDefaults.ContentPadding

@Composable
internal fun ThemedDialogButton(
    label: String,
    modifier: Modifier = Modifier,
    tone: DialogButtonTone = DialogButtonTone.Neutral,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val size = modifier.heightIn(min = 48.dp)
    if (tone == DialogButtonTone.Neutral) {
        OutlinedButton(
            onClick = onClick,
            modifier = size,
            contentPadding = actionPadding(),
            shape = WinZShapes.Medium,
            enabled = enabled,
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurface
            ),
            border = preferenceEdge()
        ) { Text(label, textAlign = TextAlign.Center) }
    } else {
        Button(
            onClick = onClick,
            modifier = size,
            contentPadding = actionPadding(),
            shape = WinZShapes.Medium,
            enabled = enabled,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (tone == DialogButtonTone.Destructive) destructiveColor() else controlAccentColor(),
                contentColor = if (tone == DialogButtonTone.Destructive) Color.White else MaterialTheme.colorScheme.onPrimary
            )
        ) { Text(label, textAlign = TextAlign.Center, fontWeight = if (tone == DialogButtonTone.Accent) FontWeight.SemiBold else null) }
    }
}

@Composable
internal fun ThemedDialogActionRow(
    single: Boolean = false,
    content: @Composable (Modifier) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        when {
            single -> content(Modifier.fillMaxWidth().heightIn(min = 48.dp))
            maxWidth.value / LocalDensity.current.fontScale < 246f -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    content(Modifier.fillMaxWidth().heightIn(min = 48.dp))
                }
            }
            else -> {
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    content(Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp))
                }
            }
        }
    }
}

@Composable
internal fun ThemedDialogDismissAction(
    onDismiss: () -> Unit,
    @StringRes label: Int = R.string.ui_done,
    tone: DialogButtonTone = DialogButtonTone.Accent,
    enabled: Boolean = true
) {
    ThemedDialogActionRow(single = true) { button ->
        ThemedDialogButton(uiStr(label), button, tone, enabled = enabled, onClick = onDismiss)
    }
}

@Composable
internal fun ThemedDialogMessage(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface
) {
    Text(
        text,
        modifier = modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        textAlign = TextAlign.Center
    )
}

@Composable
internal fun ColumnScope.ThemedConfirmationBody(
    title: String?,
    message: String,
    status: @Composable ColumnScope.() -> Unit = {}
) {
    if (title != null) ThemedDialogTitle(title, showDivider = false)
    ThemedDialogScrollBody {
        ThemedDialogMessage(message)
        status()
    }
    Spacer(Modifier.height(16.dp))
}
