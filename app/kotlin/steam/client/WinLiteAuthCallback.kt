package com.winlite.feature.stores.steam.winlitesteam


fun interface WinLiteAuthCallback {
    fun onAuthResult(result: WinLiteAuthResult)
}
