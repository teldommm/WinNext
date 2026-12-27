package ui

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.resources.R
import ui.shell.MainActivity
import ui.theme.DialogButtonTone
import ui.theme.DialogScrimColor
import ui.theme.RevealSection
import ui.theme.TablerIcons
import ui.theme.ThemedDialogDismissAction
import ui.theme.ThemedDialogScrollBody
import ui.theme.ThemedDialogSurface
import ui.theme.WinZMotion
import ui.theme.WinZOverlayTheme
import ui.theme.controlAccentColor
import ui.theme.dividerColor
import ui.toast.WinToast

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

    ThemedDialogSurface(modifier = Modifier.heightIn(max = 600.dp), cardWidth = 340.dp) {
        ThemedDialogScrollBody {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(appIcon, null, Modifier.size(56.dp))
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    uiStr(R.string.ui_version_with_name, stringResource(R.string.version), versionName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                AboutLink(R.string.ui_about_github, repository, centered = true)
            }
            HorizontalDivider(color = dividerColor())
            AboutSection(R.string.ui_about_credits, TablerIcons.Users) {
                AboutLink(R.string.ui_author_credit, repository)
                AboutLink(R.string.ui_about_ludashi, "https://github.com/StevenMXZ/Winlator-Ludashi")
                AboutLink(R.string.ui_about_pipetto, "https://github.com/Pipetto-crypto/winlator")
            }
            HorizontalDivider(color = dividerColor())
            AboutSection(R.string.ui_about_projects, TablerIcons.Cube) {
                AboutLink(R.string.ui_termux_package, "https://github.com/termux/termux-packages")
                AboutLink(R.string.ui_credit_wine, "https://www.winehq.org")
                AboutLink(R.string.ui_credit_box64, "https://github.com/ptitSeb/box64")
                AboutLink(R.string.ui_mesa_turnip_zink_wrapper, "https://github.com/xMeM/mesa/tree/wrapper")
                AboutLink(R.string.ui_credit_dxvk, "https://github.com/doitsujin/dxvk")
                AboutLink(R.string.ui_credit_vkd3d, "https://gitlab.winehq.org/wine/vkd3d")
                AboutLink(R.string.ui_credit_d8vk, "https://github.com/AlpyneDreams/d8vk")
                AboutLink(R.string.ui_cnc_ddraw, "https://github.com/FunkyFr3sh/cnc-ddraw")
                AboutLink(R.string.ui_credit_dxwrapper, "https://github.com/elishacloud/dxwrapper")
                AboutLink(R.string.ui_fex_emu, "https://github.com/FEX-Emu/FEX")
                AboutLink(R.string.ui_credit_libadrenotools, "https://github.com/bylaws/libadrenotools")
            }
            HorizontalDivider(color = dividerColor())
            AboutSection(R.string.ui_about_based_on, TablerIcons.Layers) {
                AboutLink(R.string.ui_about_winlator, "https://www.winlator.org")
                AboutLink(R.string.ui_glibc_fork, "https://github.com/longjunyu2/winlator/tree/use-glibc-instead-of-proot")
            }
        }
        Spacer(Modifier.height(16.dp))
        ThemedDialogDismissAction(
            onDismiss = onDismiss,
            label = R.string.ui_close,
            tone = DialogButtonTone.Neutral
        )
    }
}

private const val repository = "https://github.com/teldommm/WinNext"

@Composable
private fun AboutSection(title: Int, icon: ImageVector, content: @Composable () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val angle by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = WinZMotion.standard(),
        label = "aboutSection"
    )
    val description = stringResource(if (expanded) R.string.ui_about_expanded else R.string.ui_about_collapsed)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .semantics { stateDescription = description }
            .clickable(role = Role.Button) { expanded = !expanded }
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(21.dp))
        Spacer(Modifier.width(12.dp))
        Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Icon(TablerIcons.ChevronDown, null, Modifier.size(18.dp).rotate(angle))
    }
    RevealSection(visible = expanded, content = content)
}

@Composable
private fun AboutLink(label: Int, url: String, centered: Boolean = false) {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    val accent = controlAccentColor()
    Row(
        (if (centered) Modifier else Modifier.fillMaxWidth())
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button) {
                try {
                    handler.openUri(url)
                } catch (_: IllegalArgumentException) {
                    WinToast.show(context, R.string.ui_about_open_failed)
                }
            }
            .padding(start = if (centered) 10.dp else 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(label),
            modifier = Modifier.weight(1f, fill = !centered),
            style = MaterialTheme.typography.bodyMedium,
            color = if (centered) accent else MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.width(8.dp))
        Icon(TablerIcons.ExternalLink, null, Modifier.size(17.dp), tint = accent)
    }
}
