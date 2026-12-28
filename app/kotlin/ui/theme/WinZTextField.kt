package ui.theme

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.resources.R

@Composable
private fun fieldFill() = MaterialTheme.colorScheme.onSurface.copy(alpha = .055f)

// Observe the IME in the field's own window, including dialogs and the in-game overlay.
@Composable
private fun Modifier.trackInputFocus(): Modifier {
    var focused by remember { mutableStateOf(false) }
    if (focused) ClearFocusWhenKeyboardHides(LocalFocusManager.current)
    return onFocusChanged { focused = it.isFocused }
}

@Composable
internal fun WinZTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable () -> Unit,
    enabled: Boolean = true,
    isError: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = 1,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    prefix: (@Composable () -> Unit)? = null,
    suffix: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    textStyle: TextStyle = LocalTextStyle.current,
    keyboardActions: KeyboardActions? = null
) {
    val accent = controlAccentColor()
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.trackInputFocus(),
        textStyle = textStyle,
        enabled = enabled,
        label = label,
        isError = isError,
        singleLine = maxLines == 1,
        minLines = minLines,
        maxLines = maxLines,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        prefix = prefix,
        suffix = suffix,
        supportingText = supportingText,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions ?: KeyboardActions(
            onDone = { focus.clearFocus() },
            onSearch = { focus.clearFocus() }
        ),
        shape = WinZShapes.Small,
        colors = OutlinedTextFieldDefaults.colors(
            cursorColor = accent,
            focusedBorderColor = accent,
            focusedLabelColor = accent,
            unfocusedBorderColor = Color.Transparent,
            unfocusedContainerColor = fieldFill()
        )
    )
}

@Composable
internal fun WinZNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier,
    label: @Composable () -> Unit,
    isError: Boolean = false,
    imeAction: ImeAction = ImeAction.Done,
    maxDigits: Int = 4,
    suffix: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null
) {
    WinZTextField(
        value = value,
        onValueChange = { onValueChange(it.filter(Char::isDigit).take(maxDigits)) },
        modifier = modifier,
        label = label,
        suffix = suffix,
        supportingText = supportingText,
        isError = isError,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction)
    )
}

@Composable
internal fun WinZSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    active: Boolean = true
) {
    val shape = WinZShapes.Small
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    if (focused) ClearFocusWhenKeyboardHides(focusManager)
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        enabled = active,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(controlAccentColor()),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        decorationBox = { innerTextField ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(shape)
                    .background(fieldFill())
                    .border(if (focused) 2.dp else 0.dp, if (focused) controlAccentColor() else Color.Transparent, shape)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    TablerIcons.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    if (query.isEmpty()) {
                        Text(
                            hint,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    innerTextField()
                }
                AnimatedVisibility(
                    visible = query.isNotEmpty(),
                    enter = fadeIn(tween(130)) + scaleIn(tween(130), initialScale = 0.8f),
                    exit = fadeOut(tween(100)) + scaleOut(tween(100), targetScale = 0.8f)
                ) {
                    // The touch area is the field's full height and 36dp wide (it used to be just
                    // the 20dp glyph). Shifted 8dp into the end padding so the cross stays exactly
                    // where it was drawn before.
                    Box(
                        modifier = Modifier
                            .offset(x = 8.dp)
                            .size(width = 36.dp, height = 44.dp)
                            .clip(WinZShapes.Small)
                            .clickable(onClickLabel = stringResource(R.string.ui_clear_search)) { onQueryChange("") },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            TablerIcons.X,
                            contentDescription = stringResource(R.string.ui_clear),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    )
}
