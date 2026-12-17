package com.winlator.cmod.contentdialog

import org.json.JSONException
import org.json.JSONObject

class DriverRepo(@JvmField val name: String, @JvmField val apiUrl: String) {
    @Throws(JSONException::class)
    fun toJson(): JSONObject = JSONObject().put("name", name).put("url", apiUrl)

    companion object {
        @JvmStatic
        fun fromJson(json: JSONObject): DriverRepo =
            DriverRepo(json.optString("name", "Unknown Repo"), json.optString("url", ""))
    }
}
