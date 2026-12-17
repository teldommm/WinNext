package com.winlite.winhandler

internal fun interface OnGetProcessInfoListener {
    fun onProcesses(records: ByteArray)
}
