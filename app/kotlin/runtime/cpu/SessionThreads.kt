package com.winlator.cmod

import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.GameThreadHints
import com.winlator.cmod.core.ThreadPlacementController
import com.winlator.cmod.widget.NativeX11View

/** Owns the placement controller shared by placement and frame hints for one display session. */
internal class SessionThreads {
    private var threadPlacementController: ThreadPlacementController? = null
    private var gameThreadHints: GameThreadHints? = null

    fun startPlacement(container: Container?, shortcut: Shortcut?) {
        val fallback = container?.getExtra("threadPlacement", "0") ?: "0"
        val enabled = shortcut?.getExtra("threadPlacement", fallback) ?: fallback
        if (enabled != "1") return
        if (threadPlacementController == null) threadPlacementController = ThreadPlacementController.create()
        threadPlacementController?.start()
    }

    fun stopPlacement(release: Boolean) {
        val controller = threadPlacementController ?: return
        if (release) {
            controller.release()
            threadPlacementController = null
        } else {
            controller.stop()
        }
    }

    fun startHints(container: Container?, shortcut: Shortcut?, view: NativeX11View?) {
        if (gameThreadHints != null || view == null || !GameThreadHints.isSupported()) return
        val fallback = container?.getExtra(GameThreadHints.EXTRA_ENABLED, "0")
        if ((shortcut?.getExtra(GameThreadHints.EXTRA_ENABLED, fallback) ?: fallback) != "1") return
        val controller = threadPlacementController ?: ThreadPlacementController.create()?.also {
            threadPlacementController = it
        } ?: return
        gameThreadHints = GameThreadHints.create(view.context, controller, view.nativeDisplayHandle())
        if (gameThreadHints != null) view.setThreadHintsFrameMeterEnabled(true)
    }

    fun stopHints(view: NativeX11View?) {
        val hints = gameThreadHints ?: return
        hints.close()
        gameThreadHints = null
        view?.setThreadHintsFrameMeterEnabled(false)
    }
}
