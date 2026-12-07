package com.exkor.kittyaddon.compat

import com.google.gson.JsonObject

fun JsonObject.writeInputSystem() = addProperty("inputSystem", "SDL")

fun isLegacyKeybind(obj: JsonObject) = obj.get("inputSystem")?.asString != "SDL"

fun migrateLegacyKey(key: Int, isMouse: Boolean) = LegacyKeybinds.from(key, isMouse)
