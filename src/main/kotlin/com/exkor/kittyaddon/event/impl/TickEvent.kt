package com.exkor.kittyaddon.event.impl

import com.exkor.kittyaddon.event.Event

abstract class TickEvent: Event(false) {
    object Start: TickEvent()
    object End: TickEvent()
    object Server: TickEvent()
}