package ui.session

import android.view.View
import android.widget.FrameLayout
import ui.hud.HudSettings
import app.resources.R
import container.Shortcut
import runtime.x11.NativeX11View
import ui.hud.FrameRating
import ui.hud.HudView
import ui.session.sidebar.HudPanelCallbacks
import ui.session.sidebar.HudPanelState
import ui.session.sidebar.HudSidebarPanelHost
import ui.session.sidebar.IngameSidebarController

internal class SessionHud(
    private val activity: XServerDisplayActivity,
    private val root: FrameLayout,
    private val renderer: NativeX11View,
    private val graphicsDriverConfig: HashMap<String, String>,
    private val shortcut: Shortcut?
) {
    private val prefs = HudSettings(activity, shortcut, requireNotNull(activity.container))
    private var classicHud: FrameRating? = null
    private var modernHud: HudView? = null

    fun showInitialMode() {
        val mode = prefs.mode
        if (mode == 1 || mode == 2) enableHudLazily(mode)
    }

    fun attachSidebar(sidebar: IngameSidebarController, enableLogs: Boolean, showLogs: () -> Unit) {
        val currentMode = prefs.mode
        fun saveMode(mode: Int): Boolean {
            if (prefs.put("hudMode" to mode)) return true
            attachSidebar(sidebar, enableLogs, showLogs)
            return false
        }
        val state = HudPanelState(
            prefs, currentMode != 0, prefs.modern, HudView.getSavedScalePercent(prefs),
            HudView.getSavedAlphaPercent(prefs), FrameRating.getSavedScalePercent(prefs),
            FrameRating.getSavedAlphaPercent(prefs), enableLogs
        )
        HudSidebarPanelHost.attach(sidebar, R.id.LLSubFPS, state, object : HudPanelCallbacks {
            override fun onHudMasterToggled(enabled: Boolean, styleIsModern: Boolean) {
                val style = if (!enabled) 0 else if (styleIsModern) 2 else 1
                if (!saveMode(style)) return
                if (enabled) {
                    enableHudLazily(style)
                } else {
                    classicHud?.disableByUser()
                    modernHud?.disableByUser()
                    renderer.setFrameRating(null)
                }
            }

            override fun onStyleChanged(isModern: Boolean) {
                val style = if (isModern) 2 else 1
                if (!saveMode(style)) return
                classicHud?.disableByUser()
                modernHud?.disableByUser()
                enableHudLazily(style)
            }

            override fun onHudScale(percent: Int, commit: Boolean, isModern: Boolean) {
                val scale = percent / 50f
                val saved = if (isModern) modernHud?.setHudScale(scale, commit) else classicHud?.setHudScale(scale, commit)
                if (saved == false) attachSidebar(sidebar, enableLogs, showLogs)
            }

            override fun onHudAlpha(percent: Int, commit: Boolean, isModern: Boolean) {
                val saved = if (isModern) modernHud?.setHudAlpha(percent / 100f, commit) else classicHud?.setHudAlpha(percent / 100f, commit)
                if (saved == false) attachSidebar(sidebar, enableLogs, showLogs)
            }

            override fun onShowLogs() {
                showLogs()
            }
        })
    }

    private fun enableHudLazily(style: Int) {
        if (style == 2) {
            val hud = modernHud ?: HudView(activity, prefs).also {
                modernHud = it
                it.visibility = View.GONE
                root.addView(it)
            }
            hud.enableByUser()
            renderer.setFrameRating(hud)
        } else {
            val hud = classicHud ?: FrameRating(activity, graphicsDriverConfig, prefs).also {
                classicHud = it
                it.visibility = View.GONE
                root.addView(it, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
                ))
            }
            hud.enableByUser()
            renderer.setFrameRating(hud)
        }
    }
}
