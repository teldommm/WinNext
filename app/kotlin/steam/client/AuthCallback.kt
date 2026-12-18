package com.winlite.steam.client


fun interface WinLiteAuthCallback {
    fun onAuthResult(result: WinLiteAuthResult)
}
