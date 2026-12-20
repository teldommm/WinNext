package input

import org.junit.Assert.*
import org.junit.Test

class InputDefaultsTest {
    private val container = mutableMapOf("controlsProfile" to "3", "cursorSpeedPercent" to "125",
        "showControls" to "1", "controlsOpacity" to "85", "mouseWarpOverride" to "enable")

    private fun start(game: Map<String, String>?) = InputDefaults.resolve(
        { container[it].orEmpty() }, { game?.get(it).orEmpty() }
    )

    @Test fun desktopAndUnmodifiedShortcutUseContainer() {
        assertEquals(start(null), start(emptyMap()))
        assertEquals(3, start(null).profile)
        assertEquals(125, start(null).speed)
        assertEquals("enable", start(null).warp)
    }

    @Test fun distinctOverridesSurviveAContainerChange() {
        container["controlsOpacity"] = "75"
        val game = mutableMapOf("controlsProfile" to "0", "showControls" to "0",
            "controlsOpacity" to "85", "mouseWarpOverride" to "force")
        container["controlsProfile"] = "4"
        container["controlsOpacity"] = "40"
        container["cursorSpeedPercent"] = "150"
        val current = start(game)
        assertEquals(0, current.profile)
        assertFalse(current.showControls)
        assertEquals(85, current.opacity)
        assertEquals(150, current.speed)
        assertEquals("force", current.warp)
        assertEquals(4, start(emptyMap()).profile)
        game.remove("controlsOpacity")
        assertEquals(40, start(game).opacity)
        assertEquals(0, start(game).profile)
    }

    @Test fun invalidSettingsAndRangeLimits() {
        val input = start(mapOf("cursorSpeedPercent" to "999", "controlsOpacity" to "-10",
            "controlsProfile" to "-1", "mouseWarpOverride" to "invalid", "showControls" to "2"))
        assertEquals(200, input.speed)
        assertEquals(0, input.opacity)
        assertEquals(3, input.profile)
        assertEquals("enable", input.warp)
        assertTrue(input.showControls)
    }

    @Test fun storedFalseDoesNotFallBackToTrue() {
        val game = mapOf("tapToClick" to "0", "cursorLock" to "0", "hideCursor" to "1",
            "touchFeedback" to "1", "autoHide" to "1", "enableRelativeMouse" to "1", "touchMode" to "2")
        val input = start(game)
        assertFalse(input.tap)
        assertFalse(input.capture)
        assertTrue(input.hideCursor && input.feedback && input.autoHide && input.relative)
        assertEquals(2, input.mode)
        assertTrue(start(null).tap)
    }

    @Test fun editorAndLaunchDefaultsAgree() {
        assertEquals(InputDefaults.resolve({ "" }, { "" }),
            InputDefaults.resolve({ InputDefaults.fields[it].orEmpty() }, { "" }))
    }
}
