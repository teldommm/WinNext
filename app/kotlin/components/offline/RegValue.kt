package com.winlator.cmod.components.offline

/** One value to write to a Wine registry file. */
class RegValue(
    val hive: String,
    val key: String,
    name: String?,
    val type: String,
    val data: Any?,
) {
    val name = name.orEmpty()
}
