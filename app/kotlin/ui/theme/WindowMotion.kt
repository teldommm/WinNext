package ui.theme

import android.app.Application
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.WindowRecomposerPolicy
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer

// Install before the first window. Material controls, sheets and custom animations then
// read the same live scale, including animations already running when the switch changes.
internal object WindowMotion : MotionDurationScale {
    private val systemScale = mutableFloatStateOf(1f)
    override val scaleFactor: Float
        get() = if (ThemeManager.reducedMotion) 0f else systemScale.floatValue

    @OptIn(InternalComposeUiApi::class)
    fun install(app: Application) {
        ThemeManager.currentTheme(app)
        // Supplying our own MotionDurationScale replaces Compose's Android settings observer.
        // Observe once for the lifetime of the app without retaining any activity or window.
        val resolver = app.contentResolver
        val key = Settings.Global.ANIMATOR_DURATION_SCALE
        fun refresh() {
            systemScale.floatValue = Settings.Global.getFloat(resolver, key, 1f).coerceAtLeast(0f)
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(key), false,
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = refresh()
            }
        )
        refresh()
        WindowRecomposerPolicy.setFactory { root ->
            root.createLifecycleAwareWindowRecomposer(coroutineContext = WindowMotion)
        }
    }
}
