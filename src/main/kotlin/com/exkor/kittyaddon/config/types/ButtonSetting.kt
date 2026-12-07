package com.exkor.kittyaddon.config.types

import com.exkor.kittyaddon.config.ConfigHolder

class ButtonSetting(name: String, val clickSound: Boolean = true, private val action: () -> Unit): ConfigHolder<Unit>(name, Unit) {
    operator fun invoke() = action.invoke()
}