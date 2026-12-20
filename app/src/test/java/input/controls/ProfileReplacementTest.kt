package input.controls

import org.junit.Assert.*
import org.junit.Test

class ProfileReplacementTest {
    @Test fun inheritClearsGameSelectionAndTurnsContainerOff() {
        var game: String? = "4"
        var container = "4"
        val edits = ProfileReplacement()
        edits.add(container) { container = it ?: "0"; true }
        edits.add(game!!) { game = it; true }
        assertTrue(edits.commit(null, { fail() }) {
            assertEquals("0", container)
            assertNull(game)
            true
        })
    }

    @Test fun explicitOffIsNotInheritance() {
        var game: String? = "4"
        val edits = ProfileReplacement()
        edits.add(game!!) { game = it; true }
        assertTrue(edits.commit(0, { fail() }) { true })
        assertEquals("0", game)
    }

    @Test fun failedAssignmentRestoresEarlierWritesAndKeepsFile() {
        val events = mutableListOf<String?>()
        val edits = ProfileReplacement()
        edits.add("4") { events.add(it) }
        edits.add("4") { false }
        assertFalse(edits.commit(9, { fail() }) { fail("Unexpected delete"); true })
        assertEquals(listOf("9", "4"), events)
    }

    @Test fun failedDeleteRestoresAssignmentsInReverseOrder() {
        val events = mutableListOf<String>()
        val edits = ProfileReplacement()
        edits.add("4") { events.add("first=$it") }
        edits.add("4") { events.add("second=$it") }
        assertFalse(edits.commit(9, { fail() }) { false })
        assertEquals(listOf("first=9", "second=9", "second=4", "first=4"), events)
    }

    @Test fun rollbackContinuesWhenOneRestoreFails() {
        var restored = false
        var errors = 0
        val edits = ProfileReplacement()
        edits.add("4") { restored = it == "4"; true }
        edits.add("4") { it != "4" }
        assertFalse(edits.commit(9, { errors++ }) { false })
        assertEquals(1, errors)
        assertTrue(restored)
    }
}
