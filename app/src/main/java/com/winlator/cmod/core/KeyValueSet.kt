package com.winlator.cmod.core

class KeyValueSet @JvmOverloads constructor(value: String? = null) : Iterable<Array<String>> {
    private var data = value.orEmpty()

    operator fun get(key: String?): String = findValue(key).orEmpty()

    fun get(key: String?, fallback: String?): String? = findValue(key) ?: fallback

    private fun findValue(key: String?): String? {
        for ((name, value) in this) {
            if (name == key) return value
        }
        return null
    }

    fun getBoolean(key: String?, fallback: Boolean): Boolean {
        val value = get(key)
        if (value.isEmpty()) return fallback
        return value == "1" || value == "t" || value.equals("true", ignoreCase = true)
    }

    fun getFloat(key: String?, fallback: Float): Float = get(key).toFloatOrNull() ?: fallback

    fun put(key: String?, value: Any?) {
        val entry = "$key=$value"
        var start = 0
        var end = endOfEntry(start)
        while (start < end) {
            val separator = data.indexOf('=', start)
            if (data.substring(start, separator) == key) {
                data = data.replaceRange(start, end, entry)
                return
            }
            start = end + 1
            end = endOfEntry(start)
        }
        data = if (data.isEmpty()) entry else "$data,$entry"
    }

    fun put(key: String?, value: Float) = put(key, value.toString())

    private fun endOfEntry(start: Int): Int = data.indexOf(',', start).takeIf { it >= 0 } ?: data.length

    override fun iterator(): Iterator<Array<String>> = object : Iterator<Array<String>> {
        private var start = 0
        private var end = endOfEntry(start)
        private val pair = arrayOf("", "")

        override fun hasNext(): Boolean = start < end

        override fun next(): Array<String> {
            val separator = data.indexOf('=', start)
            pair[0] = data.substring(start, separator)
            pair[1] = data.substring(separator + 1, end)
            start = end + 1
            end = endOfEntry(start)
            return pair
        }
    }

    override fun toString(): String = data
}
