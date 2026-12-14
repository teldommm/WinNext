package com.winlator.cmod.winhandler

internal fun interface OnGetProcessInfoListener {
    fun onProcesses(records: ByteArray)
}
