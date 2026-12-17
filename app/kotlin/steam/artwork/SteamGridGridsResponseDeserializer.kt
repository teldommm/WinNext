package com.winlator.cmod.steamgrid

import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonParseException
import java.lang.reflect.Type

class SteamGridGridsResponseDeserializer : JsonDeserializer<SteamGridGridsResponse> {
    @Throws(JsonParseException::class)
    override fun deserialize(
        json: JsonElement,
        typeOfT: Type,
        context: JsonDeserializationContext
    ): SteamGridGridsResponse {
        val fields = json.asJsonObject
        val response = SteamGridGridsResponse()
        response.success = fields["success"]?.takeUnless(JsonElement::isJsonNull)?.asBoolean ?: false
        response.page = fields["page"]?.takeUnless(JsonElement::isJsonNull)?.asInt ?: 0
        response.total = fields["total"]?.takeUnless(JsonElement::isJsonNull)?.asInt ?: 0
        response.limit = fields["limit"]?.takeUnless(JsonElement::isJsonNull)?.asInt ?: 0

        val data = fields["data"]
        val gridType = SteamGridGridsResponse.Grid::class.java
        response.data = when {
            data == null -> null
            data.isJsonArray -> data.asJsonArray.mapTo(ArrayList()) { context.deserialize(it, gridType) }
            data.isJsonObject -> arrayListOf(context.deserialize(data, gridType))
            else -> null
        }
        return response
    }
}
