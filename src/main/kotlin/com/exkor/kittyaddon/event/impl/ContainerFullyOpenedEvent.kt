package com.exkor.kittyaddon.event.impl

import com.exkor.kittyaddon.event.Event
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack

class ContainerFullyOpenedEvent(
    val title: Component,
    val windowId: Int,
    val slotCount: Int,
    val items: HashMap<Int, ItemStack>
): Event(false)