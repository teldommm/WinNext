package runtime.guest

internal fun interface OnGetProcessInfoListener {
    fun onProcesses(records: ByteArray)
}
