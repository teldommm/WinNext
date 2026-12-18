package com.winlite.storage.network

import java.util.Locale

/** Ordering for driver labels and versioned component names. */
object VersionOrder {
    // Match a number that starts a word before falling back to one glued to letters.
    private val versionAtWordStart = Regex("""(?<![A-Za-z0-9])\d+(?:\.\d+)*""")
    private val anyVersion = Regex("""\d+(?:\.\d+)*""")
    private val shortBoxVersion = Regex("""^(?i)(?:[a-z_-]*?)0(\d)(\d)(?![\d.])""")
    private val datedFexVersion = Regex("""\d{6}""")

    /** Compare digit runs numerically and other characters case-insensitively. */
    @JvmStatic
    fun compareNatural(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val left = a[i]
            val right = b[j]
            if (left.isDigit() && right.isDigit()) {
                val startA = i
                val startB = j
                while (i < a.length && a[i].isDigit()) i++
                while (j < b.length && b[j].isDigit()) j++
                val digitsA = stripLeadingZeros(a.substring(startA, i))
                val digitsB = stripLeadingZeros(b.substring(startB, j))
                val byLength = digitsA.length.compareTo(digitsB.length)
                if (byLength != 0) return byLength
                val byValue = digitsA.compareTo(digitsB)
                if (byValue != 0) return byValue
            } else {
                val byLetter = left.lowercaseChar().compareTo(right.lowercaseChar())
                if (byLetter != 0) return byLetter.coerceIn(-1, 1)
                i++
                j++
            }
        }
        return (a.length - i).compareTo(b.length - j)
    }

    /** Put newer components first, followed by names without versions. */
    @JvmStatic
    fun compareNewestFirst(a: String, b: String): Int {
        val versionA = versionOf(a)
        val versionB = versionOf(b)
        if (versionA.isEmpty() != versionB.isEmpty()) return if (versionA.isEmpty()) 1 else -1
        for (index in 0 until maxOf(versionA.size, versionB.size)) {
            val left = versionA.getOrElse(index) { 0 }
            val right = versionB.getOrElse(index) { 0 }
            if (left != right) return right.compareTo(left)
        }

        // Put a plain name before its suffixed variants, then compare suffixes in descending order.
        val left = a.lowercase(Locale.getDefault())
        val right = b.lowercase(Locale.getDefault())
        if (left.startsWith(right) || right.startsWith(left)) return a.length.compareTo(b.length)
        return compareNatural(b, a)
    }

    private fun versionOf(name: String): IntArray {
        // Box64's 036fix means 0.3.6. FEXCore's 241214 is a date and sorts as 2412.14.
        val normalized = shortBoxVersion.replaceFirst(name, "0.$1.$2")
        val version = (versionAtWordStart.find(normalized) ?: anyVersion.find(normalized))?.value
            ?: return IntArray(0)
        val dotted = if (datedFexVersion.matches(version)) {
            version.substring(0, 4) + "." + version.substring(4)
        } else {
            version
        }
        val parts = dotted.split('.')
        return IntArray(parts.size) { parts[it].take(9).toIntOrNull() ?: 0 }
    }

    private fun stripLeadingZeros(digits: String): String {
        var start = 0
        while (start < digits.lastIndex && digits[start] == '0') start++
        return digits.substring(start)
    }
}
