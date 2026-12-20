package runtime

/** A missing key follows its parent. An explicitly empty value is still an override. */
internal object LaunchOverrides {
    fun difference(value: String?, inherited: String?): String? = value?.takeUnless { it == inherited }

    fun fields(raw: String, separator: Char): MutableMap<String, String> {
        val result = linkedMapOf<String, String>()
        for (pair in raw.split(separator)) {
            val at = pair.indexOf('=')
            if (at > 0) result[pair.substring(0, at).trim()] = pair.substring(at + 1)
        }
        return result
    }

    private fun encode(values: Map<String, String>, separator: Char) =
        values.entries.joinToString(separator.toString()) { (key, value) -> "$key=$value" }

    fun merge(base: String, local: String?, separator: Char): String {
        if (local.isNullOrEmpty()) return base
        return encode(fields(base, separator).apply { putAll(fields(local, separator)) }, separator)
    }

    fun editField(base: String, local: String, key: String, value: String, separator: Char): String? {
        val edits = fields(local, separator)
        if (fields(base, separator)[key] == value) edits.remove(key) else edits[key] = value
        return encode(edits, separator).ifEmpty { null }
    }

    fun editGraphics(base: String, local: String, before: String, after: String): String? {
        val inherited = fields(base, ';')
        val edits = fields(local, ';')
        val old = fields(before, ';')
        val new = fields(after, ';')
        for (key in old.keys + new.keys) {
            if (old[key] == new[key]) continue
            val value = new[key].orEmpty()
            if (value == inherited[key].orEmpty()) edits.remove(key) else edits[key] = value
        }
        return encode(edits, ';').ifEmpty { null }
    }

    // A changed driver cannot reuse an extension blacklist from another driver.
    fun graphics(base: String, local: String?): String {
        if (local.isNullOrEmpty()) return base
        val inherited = fields(base, ';')
        val edits = fields(local, ';')
        if ("version" in edits && edits["version"] != inherited["version"]) {
            inherited.remove("blacklistedExtensions")
        }
        inherited.putAll(edits)
        return encode(inherited, ';')
    }

    data class Environment(val values: String?, val removed: String?) {
        fun resolve(base: EnvVars): EnvVars {
            if (values == "") return EnvVars()
            return EnvVars().apply {
                putAll(base)
                for (key in EnvVars(removed)) remove(key)
                putAll(values)
            }
        }
    }

    fun environment(base: EnvVars, edited: EnvVars): Environment {
        val changed = EnvVars()
        val removed = EnvVars()
        for (key in edited) if (!base.has(key) || edited[key] != base[key]) changed.put(key, edited[key])
        for (key in base) if (!edited.has(key)) removed.put(key, 1)
        return Environment(changed.toString().ifEmpty { null }, removed.toString().ifEmpty { null })
    }
}
