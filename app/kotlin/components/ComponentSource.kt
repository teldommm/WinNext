package com.winlator.cmod.components

import android.content.Context

/** Supplies local and remote rows to the component manager. */
interface ComponentSource {
    fun title(): String

    /** Blocks on network I/O. A partial refresh can update rows before reporting a failure. */
    @Throws(ComponentException::class)
    fun refresh(context: Context)

    /** Uses local state and the last refresh. */
    fun entries(context: Context): List<ComponentEntry>
}
