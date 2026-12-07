package com.exkor.kittyaddon.event.impl

import com.exkor.kittyaddon.event.Event
import com.exkor.kittyaddon.utils.ChatUtils.formattedText
import com.exkor.kittyaddon.utils.ChatUtils.unformattedText
import net.minecraft.network.chat.Component

class PrintMessageEvent(val component: Component): Event(cancelable = true) {
    val formattedText by lazy { component.formattedText }
    val unformattedText by lazy { component.unformattedText }
}