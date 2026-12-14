package com.winlator.cmod.inputcontrols

import android.util.JsonReader
import android.util.JsonToken
import java.io.IOException
import java.util.EnumMap
import org.json.JSONException
import org.json.JSONObject

class ControlAppearance private constructor(private val colors: EnumMap<Layer, Int>) {
    enum class Layer(internal val key: String) {
        FILL("fill"),
        SYMBOL("symbol"),
        OUTLINE("outline"),
        PRESSED_FILL("pressedFill"),
        PRESSED_SYMBOL("pressedSymbol"),
        PRESSED_OUTLINE("pressedOutline"),
        STICK_CAP("stickCap"),
        STICK_CAP_OUTLINE("stickCapOutline"),
        HELD_STICK_CAP("heldStickCap"),
        HELD_STICK_CAP_OUTLINE("heldStickCapOutline");

        fun idleLayer(): Layer = when (this) {
            PRESSED_FILL -> FILL
            PRESSED_SYMBOL -> SYMBOL
            PRESSED_OUTLINE -> OUTLINE
            HELD_STICK_CAP -> STICK_CAP
            HELD_STICK_CAP_OUTLINE -> STICK_CAP_OUTLINE
            else -> this
        }

        fun usesPressedPreview(): Boolean = idleLayer() != this
    }

    // Null means inherited. Zero is a valid transparent color.
    fun getColor(layer: Layer): Int? = colors[layer]

    fun withColor(layer: Layer, color: Int?): ControlAppearance {
        val updated = EnumMap(colors)
        if (color == null) updated.remove(layer) else updated[layer] = color
        return ControlAppearance(updated)
    }

    @Throws(JSONException::class)
    fun writeTo(parent: JSONObject) {
        if (colors.isEmpty()) return
        val data = JSONObject()
        for ((layer, color) in colors) data.put(layer.key, color)
        parent.put("appearance", data)
    }

    companion object {
        @JvmField
        val DEFAULT = ControlAppearance(EnumMap(Layer::class.java))

        private val layersByKey = Layer.entries.associateBy(Layer::key)

        @JvmStatic
        fun fromJson(data: JSONObject?): ControlAppearance {
            if (data == null) return DEFAULT
            val colors = EnumMap<Layer, Int>(Layer::class.java)
            for (layer in Layer.entries) {
                val color = data.opt(layer.key) as? Int ?: continue
                colors[layer] = color
            }
            return ControlAppearance(colors)
        }

        @JvmStatic
        @Throws(IOException::class)
        fun read(reader: JsonReader): ControlAppearance {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                reader.skipValue()
                return DEFAULT
            }
            val colors = EnumMap<Layer, Int>(Layer::class.java)
            reader.beginObject()
            while (reader.hasNext()) {
                val layer = layersByKey[reader.nextName()]
                if (layer == null || reader.peek() != JsonToken.NUMBER) {
                    reader.skipValue()
                } else {
                    val color = reader.nextString().toIntOrNull() ?: continue
                    colors[layer] = color
                }
            }
            reader.endObject()
            return ControlAppearance(colors)
        }
    }
}
