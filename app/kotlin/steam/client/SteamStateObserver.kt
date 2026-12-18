package steam.client


interface SteamStateObserver {
    fun onStateChanged(state: Int)
    fun onClientMessage(emsg: Int, eresult: Int, body: ByteArray)
}
