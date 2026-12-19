package input

import org.junit.Assert.*
import org.junit.Test
import runtime.guest.GamepadMode

class InputDefaultsTest {
    private val defaults = InputDefaults(7, 85, 1, true, true, false, "disable", true, false, true)

    @Test fun perGameChangesDoNotPinOtherFields() {
        val game = mutableMapOf(InputDefaults.RELATIVE to "0")
        assertFalse(defaults.forGame { game[it].orEmpty() }.relative)
        val changed = defaults.copy(speed = 120, profile = 11)
        assertEquals(changed.copy(relative = false), changed.forGame { game[it].orEmpty() })
        game.clear()
        assertEquals(changed, changed.forGame { game[it].orEmpty() })
    }

    @Test fun disabledIsNotInherited() {
        val game = defaults.forGame { "0" }
        assertEquals(0, game.profile)
        assertEquals(0, game.mode)
        assertEquals(10, game.speed)
        assertFalse(game.relative)
        assertEquals(0, defaults.profileId(game.profile) { true })
    }

    @Test fun profileUsesIdAndFallsBackOnDeletion() {
        val ids = mutableListOf(8, 7, 2)
        assertEquals(8, defaults.profileId(8, ids::contains))
        ids.reverse()
        assertEquals(8, defaults.profileId(8, ids::contains))
        ids.remove(8)
        assertEquals(7, defaults.profileId(8, ids::contains))
        ids.remove(7)
        assertEquals(0, defaults.profileId(8, ids::contains))
    }

    @Test fun invalidSettingsAndSpeedLimits() {
        assertEquals(defaults, defaults.forGame { "invalid" })
        assertEquals(200, defaults.forGame { "999" }.speed)
        assertEquals(1, defaults.forGame { "999" }.mode)
    }

    @Test fun exclusiveModes() {
        assertEquals(GamepadMode.BOTH, GamepadMode.fromSettings(false, 0))
        assertEquals(GamepadMode.NONE, GamepadMode.fromSettings(true, 0))
        assertEquals(GamepadMode.XINPUT, GamepadMode.fromSettings(true, 4))
        assertEquals(GamepadMode.DINPUT, GamepadMode.fromSettings(true, 8))
        assertEquals(GamepadMode.BOTH, GamepadMode.fromSettings(true, 12))
    }
}
