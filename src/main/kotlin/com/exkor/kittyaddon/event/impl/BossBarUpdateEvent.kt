package com.exkor.kittyaddon.event.impl

import com.exkor.kittyaddon.event.Event
import net.minecraft.network.chat.Component

class BossBarUpdateEvent(val name: Component, val progress: Float): Event(false)