package ui.session

import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import app.resources.R
import container.Container
import container.Shortcut
import runtime.x11.NativeX11View
import ui.UiStrings
import ui.hud.FrameRating
import ui.hud.HudView
import ui.session.sidebar.HudPanelCallbacks
import ui.session.sidebar.HudPanelState
import ui.session.sidebar.HudSidebarPanelHost
import ui.session.sidebar.IngameSidebarController
import ui.toast.WinToast

internal class SessionHud(
    private val activity: XServerDisplayActivity,
    private val root: FrameLayout,
    private val renderer: NativeX11View,
    private val graphicsDriverConfig: HashMap<String, String>,
    private val container: Container?,
    private val shortcut: Shortcut?
) {
    private var classicHud: FrameRating? = null
    private var modernHud: HudView? = null

    fun showInitialMode() {
        val mode = resolveMode(container, shortcut)
        if (mode == 1 || mode == 2) enableHudLazily(mode)
    }

    fun attachSidebar(sidebar: IngameSidebarController, enableLogs: Boolean, showLogs: () -> Unit) {
        val currentMode = when {
            modernHud != null -> 2
            classicHud != null -> 1
            else -> resolveMode(container, shortcut)
        }
        val state = HudPanelState(
            currentMode != 0, currentMode == 2, HudView.getSavedScalePercent(activity),
            HudView.getSavedAlphaPercent(activity), FrameRating.getSavedScalePercent(activity),
            FrameRating.getSavedAlphaPercent(activity), enableLogs
        )
        HudSidebarPanelHost.attach(sidebar, R.id.LLSubFPS, state, object : HudPanelCallbacks {
            override fun onHudMasterToggled(enabled: Boolean, styleIsModern: Boolean) {
                val style = if (!enabled) 0 else if (styleIsModern) 2 else 1
                if (enabled) {
                    enableHudLazily(style)
                } else {
                    classicHud?.disableByUser()
                    modernHud?.disableByUser()
                    renderer.setFrameRating(null)
                }
                saveHudMode(style)
            }

            override fun onStyleChanged(isModern: Boolean) {
                val style = if (isModern) 2 else 1
                classicHud?.disableByUser(false)
                modernHud?.disableByUser(false)
                enableHudLazily(style)
                saveHudMode(style)
            }

            override fun onHudScale(percent: Int, commit: Boolean, isModern: Boolean) {
                val scale = 1f + (percent - 50f) / 50f
                if (isModern) modernHud?.setHudScale(scale, commit) else classicHud?.setHudScale(scale, commit)
            }

            override fun onHudAlpha(percent: Int, commit: Boolean, isModern: Boolean) {
                if (isModern) modernHud?.setHudAlpha(percent / 100f, commit) else classicHud?.setHudAlpha(percent / 100f, commit)
            }

            override fun onResetHudLayout(isModern: Boolean) {
                val modern = modernHud
                val classic = classicHud
                when {
                    isModern && modern != null -> modern.resetLayout()
                    isModern -> {
                        HudView.resetSavedLayout(activity)
                        HudView.resetSavedMetrics(activity)
                    }
                    classic != null -> classic.resetLayout()
                    else -> FrameRating.resetSavedLayout(activity)
                }
                WinToast.show(activity, UiStrings.get(R.string.ui_hud_layout_reset), Toast.LENGTH_SHORT)
            }

            override fun onShowLogs() {
                showLogs()
            }
        })
    }

    private fun enableHudLazily(style: Int) {
        if (style == 2) {
            val hud = modernHud ?: HudView(activity).also {
                modernHud = it
                it.visibility = View.GONE
                root.addView(it)
            }
            hud.enableByUser()
            renderer.setFrameRating(hud)
        } else {
            val hud = classicHud ?: FrameRating(activity, graphicsDriverConfig).also {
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

    private fun saveHudMode(mode: Int) {
        val selected = shortcut
        if (selected != null) {
            selected.putExtra("hudMode", mode.toString())
            if (!selected.saveSessionData()) WinToast.show(activity, R.string.ui_shortcut_save_failed)
        } else {
            container?.let {
                it.putExtra("hudMode", mode.toString())
                it.isShowFPS = mode != 0
                if (!it.saveSessionData()) WinToast.show(activity, R.string.ui_container_save_failed)
            }
        }
    }

    companion object {
        fun resolveMode(container: Container?, shortcut: Shortcut?): Int {
            shortcut?.getExtra("hudMode")?.toIntOrNull()?.let { return it }
            val selected = container ?: return 0
            return selected.getExtra("hudMode").toIntOrNull() ?: if (selected.isShowFPS) 1 else 0
        }
    }
}
