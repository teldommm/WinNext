package steam.client


fun interface PrepareAppCallback {
    fun onPrepareResult(ok: Boolean, error: String)
}
