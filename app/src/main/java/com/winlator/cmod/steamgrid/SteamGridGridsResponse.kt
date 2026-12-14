package com.winlator.cmod.steamgrid

import com.google.gson.annotations.SerializedName

class SteamGridGridsResponse {
    @SerializedName("success")
    @JvmField var success: Boolean = false

    @SerializedName("page")
    @JvmField var page: Int = 0

    @SerializedName("total")
    @JvmField var total: Int = 0

    @SerializedName("limit")
    @JvmField var limit: Int = 0

    @SerializedName("data")
    @JvmField var data: MutableList<Grid?>? = null

    class Grid {
        @SerializedName("id")
        @JvmField var id: Int = 0

        @SerializedName("score")
        @JvmField var score: Int = 0

        @SerializedName("style")
        @JvmField var style: String? = null

        @SerializedName("url")
        @JvmField var url: String? = null

        @SerializedName("width")
        @JvmField var width: Int = 0

        @SerializedName("height")
        @JvmField var height: Int = 0

        @SerializedName("thumb")
        @JvmField var thumb: String? = null

        @SerializedName("tags")
        @JvmField var tags: List<String>? = null

        @SerializedName("author")
        @JvmField var author: Author? = null
    }

    class Author {
        @SerializedName("name")
        @JvmField var name: String? = null

        @SerializedName("steam64")
        @JvmField var steam64: String? = null

        @SerializedName("avatar")
        @JvmField var avatar: String? = null
    }
}
