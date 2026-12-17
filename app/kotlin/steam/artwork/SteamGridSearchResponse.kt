package com.winlator.cmod.steamgrid

import com.google.gson.annotations.SerializedName

class SteamGridSearchResponse {
    @SerializedName("success")
    @JvmField var success: Boolean = false

    @SerializedName("data")
    @JvmField var data: List<GameData>? = null

    class GameData {
        @SerializedName("id")
        @JvmField var id: Int = 0

        @SerializedName("name")
        @JvmField var name: String? = null

        @SerializedName("url")
        @JvmField var url: String? = null
    }
}
