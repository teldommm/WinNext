package ui

import ui.theme.narrowWindow

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import ui.theme.panelEdge
import ui.theme.fitSingleLineLabels
import ui.theme.ThemeManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.theme.SlidingPillHost
import ui.theme.SlidingPillState
import ui.theme.TablerIcons
import ui.theme.WinZMotion
import ui.theme.rememberSlidingPillState
import ui.theme.slidingPillTarget

// Portrait bottom navigation (Library / Input Controls / Settings). Rendered by MainShell
// (ui/shell/MainShell.kt) as a floating bar over the tab content; it no longer has its own
// ComposeView or native container (the WinZBottomNavigationView FrameLayout and the
// PortraitBottomNavigationHost bridge are gone). Destinations are the same main_menu_* ids
// MainActivity.navigateToMainDestination() routes.
//
// Selection: one pill (SlidingPillHost) slides from the old item to the new one while the
// icon/label tint cross-fades alongside it, in step with the tab slide in MainShell. When the
// selected tab has no button here (File Manager) the pill fades out. A press gives a small
// scale-down of the icon so a tap is acknowledged immediately.

@Composable
internal fun PortraitBottomNavigation(
    selected: Int,
    onNavigate: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val pill = rememberSlidingPillState()
    val fullLabels = listOf(stringResource(R.string.ui_library), stringResource(R.string.ui_input_controls), stringResource(R.string.settings))
    val bg = MaterialTheme.colorScheme.background
    Box(modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, bg.copy(alpha = .94f))))
        .padding(top = 18.dp), contentAlignment = Alignment.BottomCenter) {
        BoxWithConstraints(Modifier.widthIn(max = 470.dp).fillMaxWidth()) {
            val budget = (maxWidth - 12.dp) / 3 - 10.dp
            val style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
            val full = fitSingleLineLabels(fullLabels, style, budget, budget, 22.dp, widestOnly = true)
            val shorten = full.style.fontSize.value < 11f
            val labels = if (shorten) listOf(fullLabels[0], stringResource(R.string.ui_cat_input), fullLabels[2])
                else fullLabels
            val fit = if (shorten) fitSingleLineLabels(labels, style, budget, budget, 22.dp, widestOnly = true)
                else full
            Surface(
                modifier = Modifier.fillMaxWidth().height(if (narrowWindow()) 66.dp else 74.dp),
                shape = CircleShape,
                shadowElevation = 6.dp,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = panelEdge()
            ) {
                SlidingPillHost(
                    state = pill, selectedKey = selected,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = .15f),
                    cornerRadius = 31.dp,
                    modifier = Modifier.fillMaxSize().padding(6.dp)
                ) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        PortraitNavItem(pill, fit.style, R.id.main_menu_shortcuts, TablerIcons.Home, labels[0], selected == R.id.main_menu_shortcuts) {
                            onNavigate(R.id.main_menu_shortcuts)
                        }
                        PortraitNavItem(pill, fit.style, R.id.main_menu_input_controls, TablerIcons.DeviceGamepad2, labels[1], selected == R.id.main_menu_input_controls) {
                            onNavigate(R.id.main_menu_input_controls)
                        }
                        PortraitNavItem(pill, fit.style, R.id.main_menu_settings, TablerIcons.Settings, labels[2], selected == R.id.main_menu_settings) {
                            onNavigate(R.id.main_menu_settings)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.PortraitNavItem(
    pill: SlidingPillState,
    labelStyle: TextStyle,
    id: Int,
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val tint by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(WinZMotion.DurationSelectionTint),
        label = "navTint"
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed && !ThemeManager.reducedMotion) 0.92f else 1f, tween(if (ThemeManager.reducedMotion) 0 else 100), label = "navPress")

    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .slidingPillTarget(pill, id)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier
                .height(28.dp)
                .width(52.dp)
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = tint, modifier = Modifier.height(20.dp))
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            color = tint,
            style = labelStyle,
            maxLines = 1
        )
    }
}
