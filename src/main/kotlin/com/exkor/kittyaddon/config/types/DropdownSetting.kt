package com.exkor.kittyaddon.config.types

import com.exkor.kittyaddon.config.ConfigHolder
import com.exkor.kittyaddon.config.Savable
import com.google.gson.JsonElement
import com.google.gson.JsonPrimitive

class DropdownSetting(name: String, defaultValue: Int = 0, val options: List<String>): ConfigHolder<Int>(name, defaultValue), Savable {
    override fun write() = JsonPrimitive(value)
    override fun read(element: JsonElement) {
        value = element.asInt.coerceIn(0, options.lastIndex)
    }
}