package com.winlator.cmod.steamgrid

import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import retrofit2.http.Query

interface SteamGridDBApi {
    @GET("search/autocomplete/{term}")
    fun searchGame(
        @Header("Authorization") authHeader: String,
        @Path("term") searchTerm: String
    ): Call<SteamGridSearchResponse>

    @GET("grids/game/{gameId}")
    fun getGridsByGameId(
        @Header("Authorization") authToken: String,
        @Path("gameId") gameId: Int,
        @Query("styles") styles: String?,
        @Query("dimensions") dimensions: String?,
        @Query("types") types: String?
    ): Call<SteamGridGridsResponse>

    @GET("grids/steam/{appId}")
    fun getGridsBySteamAppId(
        @Header("Authorization") authToken: String,
        @Path("appId") appId: Long,
        @Query("styles") styles: String?,
        @Query("dimensions") dimensions: String?,
        @Query("types") types: String?
    ): Call<SteamGridGridsResponse>
}
