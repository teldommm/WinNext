package runtime

import input.InputDefaults
import org.junit.Assert.*
import org.junit.Test
import ui.hud.OverlayOptions

class LaunchOverridesTest {
    @Test fun explicitEqualFieldStaysPinnedUntilReset() {
        val pinned = LaunchOverrides.editField("b=1", "a", "2", ',')!!
        assertEquals("a=2,b=1", LaunchOverrides.merge("a=3,b=0", pinned, ','))
        val reset = LaunchOverrides.resetField(pinned, "a", ',')
        assertEquals("a=3,b=1", LaunchOverrides.merge("a=3,b=0", reset, ','))
        assertNull(LaunchOverrides.resetField(reset!!, "b", ','))
    }

    @Test fun editingGraphicsLeavesUnchangedFieldsInherited() {
        val edited = LaunchOverrides.editGraphics("", "version=a;mode=1", "version=a;mode=2")
        assertEquals("mode=2", edited)
        assertEquals("version=b;mode=2", LaunchOverrides.graphics("version=b;mode=3", edited))
    }

    @Test fun explicitDriverChangeDoesNotReuseBlacklist() {
        assertEquals("version=b", LaunchOverrides.graphics("version=a;blacklistedExtensions=x", "version=b"))
    }

    @Test fun environmentEditsPreserveOnlyTouchedValues() {
        val base = EnvVars("A=1 B=2 C=3")
        val edited = LaunchOverrides.editEnvironment(base, LaunchOverrides.Environment("A=0", null),
            EnvVars("A=0 B=2 C=3"), EnvVars("A=1 B=2"))
        val next = edited.resolve(EnvVars("A=9 B=8 C=7 D=6"))
        assertEquals("1", next["A"])
        assertEquals("8", next["B"])
        assertFalse(next.has("C"))
        assertEquals("6", next["D"])
    }

    @Test fun removingLastVariableDoesNotBlockFutureContainerKeys() {
        val base = EnvVars("A=1")
        val edited = LaunchOverrides.editEnvironment(base, LaunchOverrides.Environment(null, null), base, EnvVars())
        assertEquals("B=2", edited.resolve(EnvVars("A=1 B=2")).toString())
    }

    @Test fun invalidSettingsUseSameParentInEditorAndSession() {
        val input = InputDefaults.resolve({ if (it == InputDefaults.SPEED) "125" else "" }, { "invalid" })
        assertEquals("125", input.options()[InputDefaults.SPEED])
        assertEquals(input.speed.toString(), input.options()[InputDefaults.SPEED])
        assertEquals("1.5", OverlayOptions.resolve(OverlayOptions.SCALE, "NaN", "1.5"))
        assertEquals("2", OverlayOptions.resolve("hudMode", "9", "2"))
        assertEquals("0", OverlayOptions.resolve("panelStats", "0", "1"))
    }

    @Test fun defaultsAndRangesAreStableAfterRoundTrip() {
        for (key in OverlayOptions.keys) {
            val value = OverlayOptions.resolve(key, null, null)
            assertEquals(value, OverlayOptions.resolve(key, value, null))
        }
        assertEquals("65", OverlayOptions.resolve("panelOpacity", "-1", null))
        assertEquals("100", OverlayOptions.resolve(OverlayOptions.ALPHA, "110", null))
        val input = InputDefaults.resolve({ "0" }, { if (it == InputDefaults.SPEED) "130" else "" })
        val stored = input.options()
        assertEquals(input, InputDefaults.resolve({ "" }, { stored[it].orEmpty() }))
    }
}
