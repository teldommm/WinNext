package ui.theme

import androidx.compose.ui.graphics.compositeOver
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CheckboxColors
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.preference.PreferenceManager
import app.resources.R
import ui.uiStr
import kotlin.math.exp

enum class ThemeType(
    val id: String,
    @StringRes private val nameRes: Int,
    @StringRes private val descriptionRes: Int
) {
    WHITE("white", R.string.ui_theme_white, R.string.ui_theme_white_desc),
    BLACK("black", R.string.ui_theme_dark, R.string.ui_theme_dark_desc),
    AMOLED("amoled", R.string.ui_theme_amoled, R.string.ui_theme_amoled_desc);

    // Resolved when shown (resource ids in the enum, not text: enum entries are created once).
    val displayName: String get() = uiStr(nameRes)
    val description: String get() = uiStr(descriptionRes)

    companion object {
        fun fromId(id: String?): ThemeType = values().firstOrNull { it.id == id } ?: BLACK
    }
}

internal enum class Accent(val dark: Color, val light: Color) {
    Azure(Color(0xFF409CFF), Color(0xFF0066C6)),
    Violet(Color(0xFFB79AFF), Color(0xFF7542CE)),
    Mint(Color(0xFF54DBBA), Color(0xFF00755F)),
    Amber(Color(0xFFFFBE61), Color(0xFF975400)),
    Rose(Color(0xFFFF91AE), Color(0xFFBD285A));

    fun color(theme: ThemeType) = if (theme == ThemeType.WHITE) light else dark
}

object ThemeManager {
    private val accentState = mutableStateOf(Accent.Azure)
    private val compactState = mutableStateOf(false)
    private val reducedState = mutableStateOf(false)
    internal val accent get() = accentState.value
    internal val compact get() = compactState.value
    internal val reducedMotion get() = reducedState.value

    internal fun setAccent(context: Context, value: Accent) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString("ui_accent", value.name).apply()
        accentState.value = value
    }

    internal fun setCompact(context: Context, value: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean("compact_rows", value).apply()
        compactState.value = value
    }

    internal fun setReducedMotion(context: Context, value: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean("reduce_motion", value).apply()
        reducedState.value = value
    }

    private const val PREF_KEY = "winlator_ui_theme"
    private val currentState = mutableStateOf(ThemeType.BLACK)
    private var initialized = false

    private fun ensureInitialized(context: Context) {
        if (initialized) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        currentState.value = ThemeType.fromId(prefs.getString(PREF_KEY, ThemeType.BLACK.id))
        val selected = prefs.getString("ui_accent", null)
        accentState.value = Accent.entries.firstOrNull { it.name == selected } ?: Accent.Azure
        compactState.value = prefs.getBoolean("compact_rows", false)
        reducedState.value = prefs.getBoolean("reduce_motion", false)
        initialized = true
    }

    @Composable
    fun currentTheme(): ThemeType {
        val context = LocalContext.current
        ensureInitialized(context)
        return currentState.value
    }

    fun currentTheme(context: Context): ThemeType {
        ensureInitialized(context)
        return currentState.value
    }

    fun setTheme(context: Context, theme: ThemeType) {
        ensureInitialized(context)
        if (currentState.value == theme) return
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
            .edit()
            .putString(PREF_KEY, theme.id)
            .apply()
        currentState.value = theme
    }
}

// Shared foreground red for destructive actions and error states in every theme.
private val DestructiveRed = Color(0xFFD03B3B)

internal fun controlAccentFor(theme: ThemeType): Color = ThemeManager.accent.color(theme)

@Composable
fun controlAccentColor(): Color = controlAccentFor(ThemeManager.currentTheme())

internal fun destructiveFor(theme: ThemeType): Color = DestructiveRed

@Composable
fun destructiveColor(): Color = destructiveFor(ThemeManager.currentTheme())

@Composable
internal fun destructiveListColor(): Color =
    if (ThemeManager.currentTheme() == ThemeType.WHITE) Color(0xFFBA1A1A)
    else Color(0xFFFFB4AB)

// These cards sit on top of the sidebar backdrop and use each theme's neutral tint.
@Composable
fun sidebarCardFillColor(): Color {
    val colors = MaterialTheme.colorScheme
    return when (ThemeManager.currentTheme()) {
        ThemeType.WHITE -> colors.surface.copy(alpha = 0.45f)
        ThemeType.BLACK -> colors.surfaceVariant.copy(alpha = 0.45f)
        ThemeType.AMOLED -> colors.surface.copy(alpha = 0.30f)
    }
}

// The selected section and session control need a stronger fill than content cards.
@Composable
fun sidebarRailHighlightColor(): Color = when (ThemeManager.currentTheme()) {
    ThemeType.BLACK -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f)
    ThemeType.WHITE -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    ThemeType.AMOLED -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
}

// One border and one divider color for the whole app (borders used to be drawn at nine
// different outlineVariant alphas, list dividers at six). Card/field/dialog outlines use
// hairlineColor(); separators between rows inside a card or list use dividerColor().
@Composable
fun hairlineColor(): Color = MaterialTheme.colorScheme.outlineVariant

@Composable
fun dividerColor(): Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)

// Checkbox and Slider counterparts of accentSwitchColors(): the selected accent, so every
// control that is "on" reads the same colour.
@Composable
fun accentCheckboxColors(): CheckboxColors = CheckboxDefaults.colors(checkedColor = controlAccentColor(), checkmarkColor = MaterialTheme.colorScheme.onPrimary)

@Composable
fun accentSliderColors(): SliderColors {
    val accent = controlAccentColor()
    return SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = .55f))
}

// Contrast the thumb against the selected accent.
@Composable
fun accentSwitchColors(): SwitchColors {
    val accent = controlAccentColor()
    val trackOff = MaterialTheme.colorScheme.surfaceVariant
    return SwitchDefaults.colors(
        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
        checkedTrackColor = accent,
        checkedBorderColor = accent,
        uncheckedThumbColor = Color.White,
        uncheckedTrackColor = trackOff,
        uncheckedBorderColor = trackOff
    )
}

// Shared dialog shell for the whole app: same transparent surface + outline border as
// every unified list/card (GroupCard, the Box64/FEX preset sheet, etc). Use this instead
// of the stock Material3 AlertDialog, which defaults to a different (opaque, borderless)
// surfaceContainerHigh look that doesn't match the rest of the app.
@Composable
fun ThemedDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(onDismissRequest = onDismissRequest) {
        ThemedDialogSurface(modifier, cardWidth, content)
    }
}

// Center the heading independently of the form or list underneath it.
@Composable
fun ThemedDialogTitle(
    text: String,
    leading: (@Composable () -> Unit)? = null,
    showDivider: Boolean = true
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
    }
    if (showDivider) {
        HorizontalDivider(Modifier.padding(vertical = if (isCompactDialogHeight()) 8.dp else 12.dp), color = dividerColor())
    } else {
        Spacer(Modifier.height(10.dp))
    }
}

// True on short screens — in practice a phone in landscape (~320–420dp tall). Dialogs then
// trim their vertical padding and allow wider forms so the same content needs fewer rows.
@Composable
fun isCompactDialogHeight(): Boolean = LocalConfiguration.current.screenHeightDp < 480

// The part of a dialog that may be taller than the screen (a message, a form, a list of rows):
// it takes only the height left over after the fixed parts (title, buttons) are measured, and
// scrolls when that isn't enough. Without it a landscape phone pushes the buttons off the card.
// For a LazyColumn use Modifier.weight(1f, fill = false) directly instead (it already scrolls).
@Composable
fun ColumnScope.ThemedDialogScrollBody(
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
        verticalArrangement = verticalArrangement,
        content = content
    )
}

// The same card surface for Compose dialogs and overlays hosted by an activity.
@Composable
fun ThemedDialogSurface(
    modifier: Modifier = Modifier,
    cardWidth: Dp? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val compact = isCompactDialogHeight()
    val size = if (cardWidth != null) {
        Modifier.width(cardWidth)
    } else {
        Modifier.widthIn(min = 280.dp, max = if (compact) 440.dp else 420.dp)
    }
    Surface(
        // Keep the card clear of the status/navigation bars and the camera cutout (the app is
        // edge-to-edge / immersive), with a small margin. This sits before the caller's modifier,
        // so taps in the margin still reach the dismiss scrim behind the card.
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .then(modifier)
            .then(size),
        shape = WinZShapes.Large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, hairlineColor())
    ) {
        Column(
            Modifier.padding(horizontal = 20.dp, vertical = if (compact) 14.dp else 20.dp),
            content = content
        )
    }
}

private val palettes by lazy {
    ThemeType.entries.associateWith { theme ->
        Accent.entries.associateWith { accent -> palette(theme, accent) }
    }
}

internal fun winLiteColorScheme(theme: ThemeType) = palettes.getValue(theme).getValue(ThemeManager.accent)

private fun palette(theme: ThemeType, accent: Accent): ColorScheme {
    val light = theme == ThemeType.WHITE
    val oled = theme == ThemeType.AMOLED
    fun tone(dark: Long, white: Long, amoled: Long = dark) =
        Color(if (light) white else if (oled) amoled else dark)
    val bg = tone(0xFF101114, 0xFFF4F6FA, 0xFF000000)
    val nav = tone(0xFF15161A, 0xFFEBEFF5, 0xFF050505)
    val card = tone(0xFF1C1E23, 0xFFFFFFFF, 0xFF101011)
    val soft = tone(0xFF292C33, 0xFFE7EBF1, 0xFF1D1D1F)
    val text = tone(0xFFF5F7FA, 0xFF16191E)
    val muted = tone(0xFFA9AFBC, 0xFF5A6373, 0xFFAFAFB3)
    val color = accent.color(theme)
    val ink = tone(0xFF071727, 0xFFFFFFFF)
    val hint = color.copy(alpha = .15f).compositeOver(card)
    return (if (light) lightColorScheme() else darkColorScheme()).copy(
        primary = color, onPrimary = ink, primaryContainer = hint, onPrimaryContainer = color,
        secondary = color, onSecondary = ink, secondaryContainer = hint, onSecondaryContainer = color,
        tertiary = muted, onTertiary = bg, tertiaryContainer = soft, onTertiaryContainer = text,
        background = bg, onBackground = text, surface = card, onSurface = text,
        surfaceVariant = soft, onSurfaceVariant = muted, surfaceTint = Color.Transparent,
        surfaceContainerLowest = bg, surfaceContainerLow = nav, surfaceContainer = card,
        surfaceContainerHigh = soft, surfaceContainerHighest = soft, surfaceDim = bg, surfaceBright = soft,
        outline = tone(0xFF595F6A, 0xFF777F8B), outlineVariant = text.copy(alpha = .10f).compositeOver(card),
        inverseSurface = text, inverseOnSurface = bg, inversePrimary = if (light) accent.dark else accent.light,
        error = DestructiveRed, onError = Color.White
    )
}

// The app's typeface: Inter (SIL Open Font License, see LICENSE-Inter-OFL.txt), bundled so the
// UI looks the same on every phone instead of whatever the ROM's default sans-serif is.
// res/font/inter_variable.ttf is Inter 4 as one variable font: the weight axis 400-700 (the four
// weights the app uses), optical size fixed at the text setting, Latin + Cyrillic + common
// punctuation/symbols only (321 KB). Characters outside that (CJK game titles, emoji) fall back
// to the system fonts as before.
@OptIn(ExperimentalTextApi::class)
private val WinZFontFamily = FontFamily(
    Font(R.font.inter_variable, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.inter_variable, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.inter_variable, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.inter_variable, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700)))
)

// Monospace face for logs and value fields (replaces the system FontFamily.Monospace).
// JetBrains Mono, static Regular / Medium / Bold from res/font. SIL OFL 1.1, (c) JetBrains.
val WinZMonoFontFamily = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold)
)

// Inter's own size-dependent tracking ("dynamic metrics", rsms.me/inter/dynmetrics): a little
// tighter as the text grows (about -0.1sp at 14sp, -0.4sp at 22sp, -1sp at 52sp), ~0 at 12sp.
// In em, not sp: many Texts override only fontSize (nav labels at 11sp, chips at 9sp); an absolute
// sp value from the base style would then be far too tight on the smaller text.
private fun interTracking(sizeSp: Float): TextUnit =
    (-0.0223f + 0.185f * exp(-0.1745f * sizeSp)).em

// Numbers that update in place (playtime, sizes, percentages, counters): tabular figures, so the
// digits keep their width and the text doesn't wobble as the value changes.
fun TextStyle.tabularNumbers(): TextStyle = this.copy(fontFeatureSettings = "tnum")

// Every style uses the bundled family with Inter's tracking. (Styles left undefined used to fall
// back to Material3's defaults, with a different family object and extra letter-spacing.)
private val AppTypography = Typography(
    displayLarge = TextStyle(fontFamily = WinZFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 52.sp, lineHeight = 58.sp, letterSpacing = interTracking(52f)),
    displayMedium = TextStyle(fontFamily = WinZFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 44.sp, lineHeight = 50.sp, letterSpacing = interTracking(44f)),
    displaySmall = TextStyle(fontFamily = WinZFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 38.sp, lineHeight = 44.sp, letterSpacing = interTracking(38f)),
    headlineLarge = TextStyle(fontFamily = WinZFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = interTracking(34f)),
    headlineMedium = TextStyle(fontFamily = WinZFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = interTracking(28f)),
    headlineSmall = TextStyle(fontFamily = WinZFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = interTracking(24f)),
    titleLarge = TextStyle(fontFamily = WinZFontFamily, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = interTracking(22f)),
    titleMedium = TextStyle(fontFamily = WinZFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 23.sp, letterSpacing = interTracking(17f)),
    titleSmall = TextStyle(fontFamily = WinZFontFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = interTracking(14f)),
    bodyLarge = TextStyle(fontFamily = WinZFontFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 23.sp, letterSpacing = interTracking(16f)),
    bodyMedium = TextStyle(fontFamily = WinZFontFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = interTracking(14f)),
    bodySmall = TextStyle(fontFamily = WinZFontFamily, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = interTracking(12f)),
    labelLarge = TextStyle(fontFamily = WinZFontFamily, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = interTracking(15f)),
    labelMedium = TextStyle(fontFamily = WinZFontFamily, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = interTracking(13f)),
    labelSmall = TextStyle(fontFamily = WinZFontFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = interTracking(11f))
)

// The app's only corner radii. Every screen uses these instead of ad-hoc
// RoundedCornerShape(N.dp) values (there used to be 14 different radii in use). Plain vals so
// they also work outside @Composable scope; MaterialTheme.shapes points at the same objects.
//  ExtraSmall  6dp — tiny swatches/badges
//  Small      10dp — icon tiles, small chips, inner tiles
//  Medium     14dp — cards, rows, fields, buttons, menus
//  Large      18dp — big cards, panels, dialogs
//  ExtraLarge 22dp — floating bars and hero cards
object WinZShapes {
    val ExtraSmall = RoundedCornerShape(6.dp)
    val Small = RoundedCornerShape(10.dp)
    val Medium = RoundedCornerShape(14.dp)
    val Large = RoundedCornerShape(18.dp)
    val ExtraLarge = RoundedCornerShape(22.dp)
}

private val AppShapes = Shapes(
    extraSmall = WinZShapes.ExtraSmall, small = WinZShapes.Small,
    medium = WinZShapes.Medium, large = WinZShapes.Large,
    extraLarge = WinZShapes.ExtraLarge
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val theme = ThemeManager.currentTheme()
    val colors = winLiteColorScheme(theme)
    ConfigureComposeHostFocus()
    HideSystemBars(theme)
    ApplyWindowBackground(colors)
    MaterialTheme(colorScheme = colors, typography = AppTypography, shapes = AppShapes) {
        val focusManager = LocalFocusManager.current
        val keyboardController = LocalSoftwareKeyboardController.current
        ClearFocusWhenKeyboardHides(focusManager)
        Surface(
            modifier = Modifier.pointerInput(Unit) {
                detectTapGestures(onTap = {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                })
            },
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground
        ) {
            // Portrait: the status bar stays visible, so the app content starts below it. The
            // inset is 0 while the bar is hidden (landscape), and windowInsetsPadding consumes it,
            // so nothing inside pads for it a second time. The Surface's background still
            // paints under the bar.
            Box(Modifier.windowInsetsPadding(WindowInsets.statusBars), propagateMinConstraints = true) { content() }
        }
    }
}

// A text field's cursor/label keep animating for as long as Compose thinks it's focused.
// Tapping a Button/Surface elsewhere already clears focus via the pointerInput above, but
// dismissing the keyboard some other way (system back button, swipe-down gesture) hides the
// IME without Compose ever being told to drop focus from the field that opened it — so the
// field is left blinking with no keyboard on screen. Watching the IME's own visibility and
// clearing focus the moment it goes away closes that gap everywhere at once.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClearFocusWhenKeyboardHides(focusManager: FocusManager) {
    val imeVisible = WindowInsets.isImeVisible
    var wasVisible by remember { mutableStateOf(imeVisible) }
    LaunchedEffect(imeVisible) {
        if (wasVisible && !imeVisible) focusManager.clearFocus()
        wasVisible = imeVisible
    }
}

@Composable
fun WinZTheme(content: @Composable () -> Unit) = AppTheme(content)

// Lightweight variant for floating overlays added directly into an existing screen
// (see AboutDialogHost / ThemedAlertHost): gives the same color scheme/typography/shapes
// as WinZTheme, but skips the opaque full-screen Surface, system-bar and focus setup that
// AppTheme applies for full-screen hosts — those would paint over/hide the screen
// the overlay is meant to float on top of.
@Composable
fun WinZOverlayTheme(content: @Composable () -> Unit) {
    val theme = ThemeManager.currentTheme()
    val colors = winLiteColorScheme(theme)
    MaterialTheme(colorScheme = colors, typography = AppTypography, shapes = AppShapes) {
        content()
    }
}

@Composable
private fun ConfigureComposeHostFocus() {
    val owner = LocalView.current
    DisposableEffect(owner) {
        val previousHighlight = owner.defaultFocusHighlightEnabled
        owner.defaultFocusHighlightEnabled = false
        val host = owner.parent as? AbstractComposeView
        val previousHostFocusable = host?.focusable
        val previousHostTouchFocus = host?.isFocusableInTouchMode
        val previousHostHighlight = host?.defaultFocusHighlightEnabled
        val previousDescendantFocus = host?.descendantFocusability
        val previousAccessibility = host?.importantForAccessibility
        host?.apply {
            isFocusableInTouchMode = false
            isFocusable = false
            descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
            defaultFocusHighlightEnabled = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        onDispose {
            owner.defaultFocusHighlightEnabled = previousHighlight
            host?.apply {
                isFocusableInTouchMode = previousHostTouchFocus!!
                focusable = previousHostFocusable!!
                descendantFocusability = previousDescendantFocus!!
                defaultFocusHighlightEnabled = previousHostHighlight!!
                importantForAccessibility = previousAccessibility!!
            }
        }
    }
}

@Composable
private fun HideSystemBars(theme: ThemeType) {
    val activity = LocalContext.current.findActivity()
    val colors = winLiteColorScheme(theme)
    // Portrait keeps the status bar visible, landscape hides the bars (see WinZSystemBars).
    ApplySystemBarsPolicy(activity?.window)
    DisposableEffect(activity, theme) {
        val window = activity?.window
        if (window != null) {
            window.setLegacySystemBarColors(colors.background.toArgb())
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            val light = theme == ThemeType.WHITE
            controller.isAppearanceLightStatusBars = light
            controller.isAppearanceLightNavigationBars = light
        }
        onDispose { }
    }
}

// Paints the window and MainActivity's root with the theme background, so nothing but the
// theme color can show before/around Compose content (e.g. during a theme switch). The native
// Toolbar/FLFragmentContainer/NavigationView tinting that used to live here is gone with those
// views.
@Composable
private fun ApplyWindowBackground(colors: ColorScheme) {
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity, colors) {
        activity?.let { host ->
            val background = colors.background.toArgb()
            host.window.decorView.setBackgroundColor(background)
            host.findViewById<View>(R.id.DrawerLayout)?.setBackgroundColor(background)
        }
        onDispose { }
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

// Bar colours only matter below API 35 (and only while the hidden bars are swiped in
// transiently); on 35+ edge-to-edge is enforced and these setters are no-ops, hence deprecated.
// Kept for older devices; the deprecation is acknowledged here, in one place.
@Suppress("DEPRECATION")
internal fun android.view.Window.setLegacySystemBarColors(color: Int) {
    statusBarColor = color
    navigationBarColor = color
}
