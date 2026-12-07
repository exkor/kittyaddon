package com.exkor.kittyaddon.config.types

import com.exkor.kittyaddon.config.ConfigHolder
import com.exkor.kittyaddon.config.Savable
import com.exkor.kittyaddon.utils.GsonUtils.gsonObject
import com.google.gson.JsonElement

class MultiCheckboxSetting(name: String, defaultValue: MutableMap<String, Boolean>): ConfigHolder<MutableMap<String, Boolean>>(name, defaultValue.toMutableMap()), Savable {
    override fun write() = gsonObject { value.forEach(::addProperty) }
    override fun read(element: JsonElement) = element.asJsonObject.entrySet().forEach { (k, v) -> value[k] = v.asBoolean }

    operator fun get(key: String) = value[key] ?: error("[MultiCheckboxSetting] $key not found")
}