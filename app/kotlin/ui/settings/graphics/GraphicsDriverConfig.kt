package com.winlator.cmod.contentdialog

/** Codec for the graphics settings stored in containers and shortcuts. */
object GraphicsDriverConfig {
    @JvmStatic
    fun parseGraphicsDriverConfig(config: String): HashMap<String, String> {
        val values = HashMap<String, String>()
        for (entry in config.split(';')) {
            if (entry.isEmpty()) continue
            val key = entry.substringBefore('=')
            if (key.isEmpty()) continue
            values[key] = entry.substringAfter('=', "").substringBefore('=')
        }
        return values
    }

    @JvmStatic
    fun toGraphicsDriverConfig(config: Map<String, String>): String =
        config.entries.joinToString(";") { (key, value) -> "$key=$value" }
}
