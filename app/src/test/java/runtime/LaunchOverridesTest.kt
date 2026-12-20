package runtime

import input.InputDefaults
import org.junit.Assert.*
import org.junit.Test
import ui.hud.OverlayOptions
import ui.session.sidebar.PanelOptions

class LaunchOverridesTest {
    @Test fun matchingFieldRestoresInheritanceWithoutChangingNeighbours() {
        val reset = LaunchOverrides.editField("a=2,b=0", "a=1,b=1", "a", "2", ',')
        assertEquals("b=1", reset)
        assertEquals("a=3,b=1", LaunchOverrides.merge("a=3,b=0", reset, ','))
        assertNull(LaunchOverrides.editField("b=0", reset!!, "b", "0", ','))
    }

    @Test fun returnToParentSpeedFollowsLaterChanges() {
        val key = InputDefaults.SPEED
        var parent = "100"
        var local = LaunchOverrides.difference("150", parent)
        fun speed() = InputDefaults.resolve({ if (it == key) parent else "" },
            { if (it == key) local.orEmpty() else "" }).speed
        assertEquals(150, speed())
        local = LaunchOverrides.difference("100", parent)
        assertNull(local)
        parent = "120"
        assertEquals(120, speed())
    }

    @Test fun offAndEmptyArePreservedOnlyWhenDifferent() {
        assertEquals("0", LaunchOverrides.difference("0", "3"))
        assertNull(LaunchOverrides.difference("0", "0"))
        assertEquals("", LaunchOverrides.difference("", "piano.sf2"))
        assertNull(LaunchOverrides.difference("", ""))
    }

    @Test fun returningToGraphicsDefaultRemovesOverride() {
        assertNull(LaunchOverrides.editGraphics("mode=2", "mode=3", "mode=3", "mode=2"))
    }

    @Test fun editingGraphicsLeavesUnchangedFieldsInherited() {
        val edited = LaunchOverrides.editGraphics("version=a;mode=1", "", "version=a;mode=1", "version=a;mode=2")
        assertEquals("mode=2", edited)
        assertEquals("version=b;mode=2", LaunchOverrides.graphics("version=b;mode=3", edited))
    }

    @Test fun explicitDriverChangeDoesNotReuseBlacklist() {
        assertEquals("version=b", LaunchOverrides.graphics("version=a;blacklistedExtensions=x", "version=b"))
    }

    @Test fun environmentEditsPreserveOnlyTouchedValues() {
        val base = EnvVars("A=1 B=2 C=3")
        val edited = LaunchOverrides.environment(base, EnvVars("A=1 B=2"))
        val next = edited.resolve(EnvVars("A=9 B=8 C=7 D=6"))
        assertEquals("9", next["A"])
        assertEquals("8", next["B"])
        assertFalse(next.has("C"))
        assertEquals("6", next["D"])
    }

    @Test fun removingLastVariableDoesNotBlockFutureContainerKeys() {
        val base = EnvVars("A=1")
        val edited = LaunchOverrides.environment(base, EnvVars())
        assertEquals("B=2", edited.resolve(EnvVars("A=1 B=2")).toString())
    }

    @Test fun invalidSettingsUseSameParentInEditorAndSession() {
        val input = InputDefaults.resolve({ if (it == InputDefaults.SPEED) "125" else "" }, { "invalid" })
        assertEquals("125", input.options()[InputDefaults.SPEED])
        assertEquals(input.speed.toString(), input.options()[InputDefaults.SPEED])
        assertEquals("1.5", OverlayOptions.resolve(OverlayOptions.SCALE, "NaN", "1.5"))
        assertEquals("2", OverlayOptions.resolve("hudMode", "9", "2"))
        assertEquals(0, PanelOptions.resolve("panelStats", "0"))
    }

    @Test fun defaultsAndRangesAreStableAfterRoundTrip() {
        for (key in OverlayOptions.keys) {
            val value = OverlayOptions.resolve(key, null, null)
            assertEquals(value, OverlayOptions.resolve(key, value, null))
        }
        assertEquals(65, PanelOptions.resolve("panelOpacity", "-1"))
        assertEquals("100", OverlayOptions.resolve(OverlayOptions.ALPHA, "110", null))
        val input = InputDefaults.resolve({ "0" }, { if (it == InputDefaults.SPEED) "130" else "" })
        val stored = input.options()
        assertEquals(input, InputDefaults.resolve({ "" }, { stored[it].orEmpty() }))
    }
}
