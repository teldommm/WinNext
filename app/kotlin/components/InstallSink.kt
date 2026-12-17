package com.winlator.cmod.components

/** Receives progress on the worker thread. */
fun interface InstallSink {
    /** Percent is 0..100, or -1 when the amount of work is unknown. */
    fun progress(label: String, percent: Int)
}
