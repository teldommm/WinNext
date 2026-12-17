package com.winlite.core

import org.json.JSONArray
import org.json.JSONException

object ArrayUtils {
    @JvmStatic
    fun toStringArray(data: JSONArray): Array<String?> = Array(data.length()) { index ->
        try {
            data.getString(index)
        } catch (_: JSONException) {
            null
        }
    }
}
