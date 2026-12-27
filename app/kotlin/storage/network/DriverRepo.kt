package storage.network

import app.resources.R
import ui.uiStr
import org.json.JSONException
import org.json.JSONObject

class DriverRepo(@JvmField val name: String, @JvmField val apiUrl: String) {
    @Throws(JSONException::class)
    fun toJson(): JSONObject = JSONObject().put("name", name).put("url", apiUrl)

    companion object {
        @JvmStatic
        fun fromJson(json: JSONObject): DriverRepo =
            DriverRepo(json.optString("name", uiStr(R.string.ui_unknown_repo)), json.optString("url", ""))
    }
}
