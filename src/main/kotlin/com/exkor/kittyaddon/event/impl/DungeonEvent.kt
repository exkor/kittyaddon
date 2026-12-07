package com.exkor.kittyaddon.event.impl

import com.exkor.kittyaddon.event.Event

abstract class DungeonEvent: Event(false) {
    class PlayerDeathEvent(val name: String, val reason: String): DungeonEvent()
    object RunEndedEvent: DungeonEvent()
}
