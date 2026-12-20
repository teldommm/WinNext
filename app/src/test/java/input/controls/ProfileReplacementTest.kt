package input.controls

import org.junit.Assert.*
import org.junit.Test

class ProfileReplacementTest {
    @Test fun inheritClearsGameSelectionAndTurnsContainerOff() {
        var game: String? = "4"
        var container: String? = "4"
        val edits = ProfileReplacement()
        edits.add(container!!) { container = it; true }
        edits.add(game!!) { game = it; true }
        assertTrue(edits.commit({ fail() }) {
            assertNull(container)
            assertNull(game)
            true
        })
    }

    @Test fun failedAssignmentRestoresEarlierWritesAndKeepsFile() {
        val events = mutableListOf<String?>()
        val edits = ProfileReplacement()
        edits.add("4") { events.add(it) }
        edits.add("4") { false }
        assertFalse(edits.commit({ fail() }) { fail("Unexpected delete"); true })
        assertEquals(listOf(null, "4"), events)
    }

    @Test fun failedDeleteRestoresAssignmentsInReverseOrder() {
        val events = mutableListOf<String>()
        val edits = ProfileReplacement()
        edits.add("4") { events.add("first=$it") }
        edits.add("4") { events.add("second=$it") }
        assertFalse(edits.commit({ fail() }) { false })
        assertEquals(listOf("first=null", "second=null", "second=4", "first=4"), events)
    }

    @Test fun rollbackContinuesWhenOneRestoreFails() {
        var restored = false
        var errors = 0
        val edits = ProfileReplacement()
        edits.add("4") { restored = it == "4"; true }
        edits.add("4") { it != "4" }
        assertFalse(edits.commit({ errors++ }) { false })
        assertEquals(1, errors)
        assertTrue(restored)
    }
}
