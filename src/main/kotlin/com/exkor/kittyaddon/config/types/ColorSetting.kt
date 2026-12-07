package com.exkor.kittyaddon.config.types

import com.exkor.kittyaddon.config.ConfigHolder
import com.exkor.kittyaddon.config.Savable
import com.google.gson.JsonElement
import com.google.gson.JsonPrimitive
import java.awt.Color

class ColorSetting(name: String, defaultValue: Color, val withAlpha: Boolean = true): ConfigHolder<Color>(name, defaultValue), Savable {
    override fun write() = JsonPrimitive(value.rgb)
    override fun read(element: JsonElement) {
        val rgb = element.asInt
        value = Color(rgb, true)
    }
}