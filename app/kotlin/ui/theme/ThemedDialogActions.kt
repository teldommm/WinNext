package ui.theme

import androidx.compose.foundation.layout.PaddingValues

import androidx.compose.ui.text.font.FontWeight
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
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
    val button = Modifier.heightIn(min = 48.dp)
    if (single) {
        content(button.fillMaxWidth())
        return
    }
    Layout(modifier = Modifier.fillMaxWidth(), content = { content(button) }) { actions, constraints ->
        // Include each button's own padding and minimum size. A short Cancel / OK pair
        // fits much narrower windows than a longer confirmation or three actions.
        val count = actions.size
        val width = constraints.maxWidth
        val gap = 10.dp.roundToPx()
        val cell = (width - gap * (count - 1)) / count.coerceAtLeast(1)
        val horizontal = count > 1 && actions.all { it.maxIntrinsicWidth(Constraints.Infinity) <= cell }
        val slot = if (horizontal) cell else width
        val spacing = if (horizontal) gap else 8.dp.roundToPx()
        val buttons = actions.map { it.measure(Constraints.fixedWidth(slot)) }
        val height = if (horizontal) buttons.maxOf { it.height }
            else buttons.sumOf { it.height } + spacing * (count - 1).coerceAtLeast(0)
        layout(width, constraints.constrainHeight(height)) {
            var offset = 0
            buttons.forEach { child ->
                if (horizontal) {
                    child.placeRelative(offset, (height - child.height) / 2)
                    offset += slot + spacing
                } else {
                    child.placeRelative(0, offset)
                    offset += child.height + spacing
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
