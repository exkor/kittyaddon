package com.exkor.kittyaddon.compat

import com.google.gson.JsonObject

fun JsonObject.writeInputSystem() {}

fun isLegacyKeybind(obj: JsonObject) = false

fun migrateLegacyKey(key: Int, isMouse: Boolean) = key
