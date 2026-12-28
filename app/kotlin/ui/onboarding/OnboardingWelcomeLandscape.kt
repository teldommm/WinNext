package ui.onboarding

import ui.theme.windowDp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.theme.TablerIcons
import ui.uiStr

@Composable
internal fun ClassicWelcomeLandscape(
    ready: State<Boolean>,
    progress: State<Int>,
    start: () -> Unit,
    skip: () -> Unit,
    retry: () -> Unit
) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = windowDp(44, 16), vertical = windowDp(24, 8)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(.9f), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.app_mark_exact), uiStr(R.string.app_name), Modifier.size(windowDp(132, 90)))
                Spacer(Modifier.height(14.dp))
                Text(uiStr(R.string.ui_welcome_to_app), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Text(uiStr(R.string.ui_your_lightweight_pc_emulator_for_android), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.width(windowDp(36, 16)))
            Column(Modifier.weight(1f)) {
                ClassicWelcomeCard(TablerIcons.Apps, uiStr(R.string.ui_get_started), uiStr(R.string.ui_choose_components), start)
                Spacer(Modifier.height(10.dp))
                ClassicWelcomeCard(TablerIcons.PlayerSkipForward, uiStr(R.string.ui_skip), uiStr(R.string.ui_use_the_components_bundled_with_app), skip)
                Spacer(Modifier.height(10.dp))
                ClassicCoreStatusCard(ready, progress, retry)
            }
        }
    }
}
