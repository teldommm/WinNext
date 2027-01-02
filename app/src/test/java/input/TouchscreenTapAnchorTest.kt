package input

import org.junit.Assert.assertEquals
import org.junit.Test

class TouchscreenTapAnchorTest {
    private val anchor = TouchscreenTapAnchor(1f)
    private var offset = 0f
    private fun tap(x: Int, t: Long, enabled: Boolean = true): Pair<Int, Int> =
        anchor.resolve(x.toFloat(), 50f, x + offset.toInt(), 50, t, enabled) { px, py ->
            floatArrayOf(px + offset, py)
        }

    @Test fun contiguousNearbyTapsDoNotChain() {
        assertEquals(100 to 50, tap(100, 0))
        anchor.update(100f, 50f, 40)
        assertEquals(100 to 50, tap(125, 100))
        anchor.update(125f, 50f, 140)
        assertEquals(150 to 50, tap(150, 200))
        assertEquals(150 to 50, tap(175, 300))
    }

    @Test fun transformedTargetIsNotReusedAfterPan() {
        assertEquals(100 to 50, tap(100, 0))
        offset = 100f
        assertEquals(205 to 50, tap(105, 100))
    }

    @Test fun movedFingerOrCancellationInvalidatesAnchor() {
        assertEquals(100 to 50, tap(100, 0))
        anchor.update(120f, 50f, 10)
        anchor.update(100f, 50f, 20)
        assertEquals(105 to 50, tap(105, 100))
        anchor.reset()
        assertEquals(110 to 50, tap(110, 150))
    }

    @Test fun longPressAndExpiredTapsDoNotSnap() {
        assertEquals(100 to 50, tap(100, 0))
        anchor.update(100f, 50f, 300)
        assertEquals(105 to 50, tap(105, 400))
        assertEquals(110 to 50, tap(110, 900))
    }

    @Test fun disabledTapToClickCannotSnap() {
        assertEquals(100 to 50, tap(100, 0, false))
        assertEquals(105 to 50, tap(105, 100, false))
        assertEquals(110 to 50, tap(110, 200))
    }
}
