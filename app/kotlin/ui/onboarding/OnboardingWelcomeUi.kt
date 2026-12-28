package ui.onboarding

import ui.theme.narrowWindow
import androidx.compose.ui.text.style.TextAlign

import ui.theme.windowDp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.resources.R
import ui.theme.TablerIcons
import ui.uiStr

@Composable
internal fun ClassicWelcome(
    ready: State<Boolean>,
    progress: State<Int>,
    start: () -> Unit,
    skip: () -> Unit,
    retry: () -> Unit
) {
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    if (landscape && !narrowWindow()) {
        ClassicWelcomeLandscape(ready, progress, start, skip, retry)
        return
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = windowDp(24, 8), vertical = windowDp(16, 8)),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.weight(.62f))
            Image(
                painterResource(R.drawable.app_mark_exact),
                uiStr(R.string.app_name),
                Modifier.size(windowDp(146, 78))
            )
            Spacer(Modifier.height(22.dp))
            Text(
                uiStr(R.string.ui_welcome_to_app),
                style = MaterialTheme.typography.displaySmall.copy(fontSize = 28.sp),
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(7.dp))
            Text(
                uiStr(R.string.ui_your_lightweight_pc_emulator_for_android),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(windowDp(26, 10)))
            ClassicWelcomeCard(
                TablerIcons.Apps,
                uiStr(R.string.ui_get_started),
                uiStr(R.string.ui_choose_components),
                start
            )
            Spacer(Modifier.height(12.dp))
            ClassicWelcomeCard(
                TablerIcons.PlayerSkipForward,
                uiStr(R.string.ui_skip),
                uiStr(R.string.ui_use_the_components_bundled_with_app),
                skip
            )
            Spacer(Modifier.height(12.dp))
            ClassicCoreStatusCard(ready, progress, retry)
            Spacer(Modifier.weight(.38f))
        }
    }
}
