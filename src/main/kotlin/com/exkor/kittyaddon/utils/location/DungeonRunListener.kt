package com.exkor.kittyaddon.utils.location

import com.exkor.kittyaddon.KittyClient.mc
import com.exkor.kittyaddon.event.EventBus
import com.exkor.kittyaddon.event.impl.ChatMessageEvent
import com.exkor.kittyaddon.event.impl.DungeonEvent
import com.exkor.kittyaddon.init.types.ISelfInit
import com.exkor.kittyaddon.utils.ChatUtils.unformattedText

/** Posts dungeon deaths and run endings from chat, for the cat's reactions. */
object DungeonRunListener: ISelfInit {
    private val DEATH = Regex("""^ ☠ (?:You were|(?<username>\w+)) (?<reason>.+?)(?: and became a ghost)?\.$""")
    private val RUN_END = Regex("""^\s*(Master Mode)? ?(?:The)? Catacombs - (Floor (.{1,3})|Entrance)$""")

    override fun init() {
        EventBus.register<ChatMessageEvent> {
            if (! LocationUtils.inDungeon) return@register
            val text = event.component.unformattedText
            when {
                RUN_END.matches(text) -> EventBus.post(DungeonEvent.RunEndedEvent)
                "reconnected" !in text -> DEATH.find(text)?.let { m ->
                    val name = m.groups["username"]?.value ?: mc.user.name
                    EventBus.post(DungeonEvent.PlayerDeathEvent(name, m.groups["reason"]?.value.orEmpty()))
                }
            }
        }
    }
}
