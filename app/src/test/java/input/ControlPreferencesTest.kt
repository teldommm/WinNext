package input

import org.junit.Assert.*
import org.junit.Test
import runtime.LaunchOverrides
import ui.hud.OverlayOptions
import ui.session.sidebar.Scaling

class ControlPreferencesTest {
    @Test fun panelHasGlobalKeysOnly() {
        assertEquals(setOf("panelLeft", "panelEdge", "panelOpacity", "panelStats", "panelRememberTab"),
            OverlayOptions.panelKeys)
        assertTrue(OverlayOptions.keys.none { it in OverlayOptions.panelKeys })
        assertTrue("hudMode" in OverlayOptions.keys)
        assertEquals("1", OverlayOptions.resolve("panelLeft", null, null))
        assertEquals("0", OverlayOptions.resolve("panelEdge", null, null))
        assertEquals("0", OverlayOptions.resolve("panelLeft", "0", null))
        assertEquals("1", OverlayOptions.resolve("panelEdge", "1", null))
    }

    @Test fun globalDefaultsCanBeOverriddenIndependently() {
        val container = mutableMapOf<String, String>()
        val game = mutableMapOf<String, String>()
        fun settings() = InputDefaults.resolve(125, 61, false,
            { container[it].orEmpty() }, { game[it].orEmpty() })
        assertEquals(125, settings().speed)
        assertEquals(61, settings().opacity)
        assertFalse(settings().capture)
        container[InputDefaults.SPEED] = "90"
        container["cursorLock"] = "1"
        assertTrue(settings().capture)
        game["cursorLock"] = "0"
        game["controlsOpacity"] = "0"
        assertEquals(90, settings().speed)
        assertEquals(0, settings().opacity)
        assertFalse(settings().capture)
        game.clear()
        assertTrue(settings().capture)
        assertEquals(61, settings().opacity)
    }

    @Test fun revertingAnOverrideFollowsLaterGlobalChanges() {
        val local = LaunchOverrides.difference("130", "130")
        assertNull(local)
        val defaults = InputDefaults.resolve(160, 40, true, { "" }, { local.orEmpty() })
        assertEquals(160, defaults.speed)
    }

    @Test fun turningOffSuperResolutionRestoresTheSampler() {
        for (base in 0..1) for (upscaler in 2..4) {
            val scaling = Scaling(base = base, mode = upscaler, enabled = true)
            val stored = scaling.options()
            val active = Scaling.read(scaling.filter, { stored[it].orEmpty() })
            assertEquals(upscaler, active.filter)
            val disabled = active.copy(enabled = false)
            assertEquals(base, disabled.filter)
            val changed = disabled.select(1 - base)
            assertEquals(1 - base, changed.filter)
            assertEquals(upscaler, changed.copy(enabled = true).filter)
        }
    }
}
