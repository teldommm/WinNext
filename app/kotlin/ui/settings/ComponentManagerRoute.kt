package ui.settings

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import runtime.wine.WineInfo
import runtime.wine.WineRuntimeGuard
import ui.onboarding.ComponentManagerContent
import ui.onboarding.OnboardingComposeHost
import ui.theme.findActivity

// Components (catalog/install/remove) as a MainShell detail entry. The logic is
// ComponentCatalogController, shared with OnboardingActivity's first-run flow; this route is its
// Host. The UI is ComponentManagerContent — rendered directly in the shell's composition (it
// used to be a separate ComposeView embedded through AndroidView, with its own theme root).
@Composable
fun ComponentManagerRoute(onClose: () -> Unit) {
    val activity = LocalContext.current.findActivity() as AppCompatActivity
    val currentOnClose by rememberUpdatedState(onClose)
    val alive = remember { booleanArrayOf(true) }

    val catalog = remember {
        ComponentCatalogController(object : ComponentCatalogController.Host {
            override fun context(): Context = activity
            override fun hostActivity(): AppCompatActivity = activity
            override fun isAlive(): Boolean = alive[0]
            override fun close() = currentOnClose()
        })
    }

    // Same order the fragment used: initialize → UI state → callbacks → attach; start() once
    // the screen is composed (DisposableEffect below).
    val ui = remember {
        catalog.initialize(null, null, Int.MIN_VALUE)
        OnboardingComposeHost.createController(
            catalog.isCoreReady,
            catalog.coreProgress,
            WineRuntimeGuard.isBundledMainInstalled(activity),
            WineRuntimeGuard.isInUse(activity, WineInfo.MAIN_WINE_VERSION.identifier())
        ).also { catalog.attachComposeController(it) }
    }
    val callbacks = remember(catalog) { catalog.createCallbacks() }

    DisposableEffect(catalog) {
        catalog.start()
        onDispose {
            alive[0] = false
            catalog.shutdown()
        }
    }

    ComponentManagerContent(ui, callbacks)
}
