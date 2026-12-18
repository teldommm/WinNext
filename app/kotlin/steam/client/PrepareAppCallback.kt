package com.winlite.steam.client


fun interface WinLitePrepareAppCallback {
    fun onPrepareResult(ok: Boolean, error: String)
}
