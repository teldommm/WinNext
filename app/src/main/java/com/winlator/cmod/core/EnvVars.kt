package com.winlator.cmod.core

import org.json.JSONArray
import org.json.JSONException

class EnvVars() : Iterable<String?> {
    private val data = LinkedHashMap<String?, String>()

    constructor(values: String?) : this() {
        putAll(values)
    }

    fun put(name: String?, value: Any?) {
        data[name] = value.toString()
    }

    fun putAll(values: String?) {
        if (values.isNullOrEmpty()) return
        if (values.startsWith(STRUCTURED_PREFIX)) {
            try {
                val entries = JSONArray(values.substring(STRUCTURED_PREFIX.length))
                for (index in 0 until entries.length()) putEntry(entries.optString(index))
                return
            } catch (_: JSONException) {
                // Older lists can start with the same characters.
            }
        }
        for (entry in values.trim { it <= ' ' }.split(WHITESPACE)) putEntry(entry)
    }

    internal fun replaceEntries(entries: Array<out String>) {
        clear()
        for (entry in entries) putEntry(entry)
    }

    private fun putEntry(entry: String) {
        val index = entry.indexOf('=')
        if (index > 0) data[entry.substring(0, index)] = entry.substring(index + 1)
    }

    fun putAll(envVars: EnvVars) {
        data.putAll(envVars.data)
    }

    operator fun get(name: String?): String = data[name].orEmpty()

    fun remove(name: String?) {
        data.remove(name)
    }

    fun has(name: String?): Boolean = data.containsKey(name)

    fun clear() = data.clear()

    fun isEmpty(): Boolean = data.isEmpty()

    override fun toString(): String {
        val entries = toStringArray()
        // The structured encoding fits on one physical line of a .desktop file.
        val structured = entries.any { entry ->
            entry.startsWith(STRUCTURED_PREFIX) || entry.any { it <= ' ' || Character.isWhitespace(it) }
        }
        return if (structured) STRUCTURED_PREFIX + JSONArray(entries.asList()) else entries.joinToString(" ")
    }

    fun toStringArray(): Array<String> = data.map { (key, value) -> "$key=$value" }.toTypedArray()

    override fun iterator(): MutableIterator<String?> = data.keys.iterator()

    private companion object {
        const val STRUCTURED_PREFIX = "@env:"
        val WHITESPACE = Regex("\\s+")
    }
}
