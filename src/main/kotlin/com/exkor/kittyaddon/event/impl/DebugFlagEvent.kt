package com.exkor.kittyaddon.event.impl

import com.exkor.kittyaddon.KittyClient
import com.exkor.kittyaddon.event.Event

abstract class DebugFlagEvent(val flag: String): Event(false) {
    class Add(flag: String): DebugFlagEvent(flag)
    class Remove(flag: String): DebugFlagEvent(flag)

    override fun cancel() {
        KittyClient.debugFlags.remove(flag)
    }
}