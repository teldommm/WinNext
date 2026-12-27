package ui

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.resources.R
import ui.shell.MainActivity
import ui.theme.DialogButtonTone
import ui.theme.DialogScrimColor
import ui.theme.ThemedDialogDismissAction
import ui.theme.ThemedDialogScrollBody
import ui.theme.ThemedDialogSurface
import ui.theme.ThemedDialogTitle
import ui.theme.WinZMotion
import ui.theme.WinZOverlayTheme
import ui.theme.controlAccentColor
import ui.theme.dividerColor

// Native bridge so any Java call site (nav-drawer "About" item, Settings row) shows
// the exact same Compose content — a single implementation, no risk of desync.
//
// Added directly into the Activity's own content view hierarchy (android.R.id.content)
// rather than a separate android.app.Dialog window: that hierarchy is already attached to
// the same window Compose already runs in elsewhere in this app (via fragments), so the
// ComposeView finds its lifecycle/viewmodel/saved-state owners for free.
object AboutDialogHost {
    @JvmStatic
    fun show(activity: MainActivity) {
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        lateinit var composeView: ComposeView
        composeView = ComposeView(activity).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                WinZOverlayTheme {
                    val visibleState = remember { MutableTransitionState(false) }
                    LaunchedEffect(Unit) { visibleState.targetState = true }
                    LaunchedEffect(visibleState.currentState) {
                        if (!visibleState.currentState && !visibleState.targetState) {
                            (composeView.parent as? ViewGroup)?.removeView(composeView)
                        }
                    }
                    val dismiss: () -> Unit = { visibleState.targetState = false }
                    // System back closes this overlay instead of reaching the screen behind it
                    // (it lives in the activity's own view tree, not a Dialog window).
                    BackHandler(enabled = visibleState.targetState) { dismiss() }
                    AnimatedVisibility(
                        visibleState = visibleState,
                        enter = WinZMotion.dialogScrimEnter(),
                        exit = WinZMotion.dialogScrimExit()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(DialogScrimColor)
                                .clickable(
                                    indication = null,
                                    interactionSource = remember { MutableInteractionSource() },
                                    onClick = dismiss
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedVisibility(
                                visibleState = visibleState,
                                enter = WinZMotion.dialogCardEnter(),
                                exit = WinZMotion.dialogCardExit()
                            ) {
                                Box(modifier = Modifier.clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {}) {
                                    AboutDialogContent(onDismiss = dismiss)
                                }
                            }
                        }
                    }
                }
            }
        }
        root.addView(
            composeView,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
    }
}

@Composable
private fun AboutDialogContent(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val versionName = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (e: PackageManager.NameNotFoundException) {
            ""
        }
    }
    val appIcon = remember(context) {
        val drawable = ContextCompat.getDrawable(context, R.mipmap.ic_launcher)
        val size = 108
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable?.setBounds(0, 0, size, size)
        drawable?.draw(canvas)
        bitmap.asImageBitmap()
    }
    ThemedDialogSurface(cardWidth = 340.dp) {
        ThemedDialogScrollBody {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(appIcon, null, Modifier.size(56.dp))
                Spacer(Modifier.height(8.dp))
                ThemedDialogTitle(stringResource(R.string.app_name), showDivider = false)
                Text(linkText("winlator.org" to "https://www.winlator.org"))
                Text(
                    uiStr(R.string.ui_version_with_name, stringResource(R.string.version), versionName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 14.dp), color = dividerColor())

            Text(stringResource(R.string.credits_and_third_party_apps), fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(linkText(uiStr(R.string.ui_author_credit, stringResource(R.string.app_name)), uiStr(R.string.ui_fork) to "https://github.com/teldommm/WinNext", ")"))
            Text(
                linkText(
                    uiStr(R.string.ui_winlator_ludashi_by_stevenmx_pipetto_crypto),
                    uiStr(R.string.ui_fork) to "https://github.com/StevenMXZ/Winlator-Ludashi",
                    ", ",
                    uiStr(R.string.ui_fork) to "https://github.com/Pipetto-crypto/winlator",
                    ")"
                )
            )
            Text(linkText(uiStr(R.string.ui_termux_package), "github.com/termux/termux-package" to "https://github.com/termux/termux-packages", ")"))
            Text(linkText(uiStr(R.string.ui_credit_wine), "winehq.org" to "https://www.winehq.org", ")"))
            Text(linkText(uiStr(R.string.ui_credit_box64), "github.com/ptitSeb/box64" to "https://github.com/ptitSeb/box64", ")"))
            Text(linkText(uiStr(R.string.ui_mesa_turnip_zink_wrapper), "github.com/xMeM/mesa" to "https://github.com/xMeM/mesa/tree/wrapper", ")"))
            Text(linkText(uiStr(R.string.ui_credit_dxvk), "github.com/doitsujin/dxvk" to "https://github.com/doitsujin/dxvk", ")"))
            Text(linkText(uiStr(R.string.ui_credit_vkd3d), "gitlab.winehq.org/wine/vkd3d" to "https://gitlab.winehq.org/wine/vkd3d", ")"))
            Text(linkText(uiStr(R.string.ui_credit_d8vk), "github.com/AlpyneDreams/d8vk" to "https://github.com/AlpyneDreams/d8vk", ")"))
            Text(linkText(uiStr(R.string.ui_cnc_ddraw), "github.com/FunkyFr3sh/cnc-ddraw" to "https://github.com/FunkyFr3sh/cnc-ddraw", ")"))
            Text(linkText(uiStr(R.string.ui_credit_dxwrapper), "github.com/elishacloud/dxwrapper" to "https://github.com/elishacloud/dxwrapper", ")"))
            Text(linkText(uiStr(R.string.ui_fex_emu), "github.com/FEX-Emu/FEX" to "https://github.com/FEX-Emu/FEX", ")"))
            Text(linkText(uiStr(R.string.ui_credit_libadrenotools), "github.com/bylaws/libadrenotools" to "https://github.com/bylaws/libadrenotools", ")"))

            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.glibc_exp_edition), fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(linkText(uiStr(R.string.ui_longjunyu2_s), uiStr(R.string.ui_glibc_fork) to "https://github.com/longjunyu2/winlator/tree/use-glibc-instead-of-proot"))

        }
        Spacer(Modifier.height(16.dp))
        ThemedDialogDismissAction(
            onDismiss = onDismiss,
            label = R.string.ui_close,
            tone = DialogButtonTone.Neutral
        )
    }
}

@Composable
private fun linkText(vararg parts: Any): AnnotatedString {
    val accent = controlAccentColor()
    return buildAnnotatedString {
        for (part in parts) {
            when (part) {
                is Pair<*, *> -> {
                    val label = part.first as String
                    val url = part.second as String
                    withLink(LinkAnnotation.Url(url, TextLinkStyles(style = SpanStyle(color = accent, textDecoration = TextDecoration.Underline)))) {
                        append(label)
                    }
                }
                else -> append(part.toString())
            }
        }
    }
}
