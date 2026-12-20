package input.controls

/** Reassign direct references first. Delete the profile only after every write succeeds. */
internal class ProfileReplacement {
    private val assignments = mutableListOf<Pair<String, (String?) -> Boolean>>()

    fun add(previous: String, write: (String?) -> Boolean) {
        assignments.add(previous to write)
    }

    fun commit(replacement: Int?, onRestoreFailure: () -> Unit, delete: () -> Boolean): Boolean {
        var changed = 0
        var deleted = false
        try {
            for ((_, write) in assignments) {
                if (!write(replacement?.toString())) return false
                changed++
            }
            deleted = delete()
            return deleted
        } finally {
            if (!deleted) for (index in changed - 1 downTo 0) {
                val (previous, write) = assignments[index]
                if (!runCatching { write(previous) }.getOrDefault(false)) onRestoreFailure()
            }
        }
    }
}
