package com.exkor.kittyaddon.event

import com.exkor.kittyaddon.event.EventBus.register
import com.exkor.kittyaddon.event.impl.*
import com.exkor.kittyaddon.features.Shortcuts
import com.exkor.kittyaddon.init.types.ISelfInit
import com.exkor.kittyaddon.utils.ChatUtils.unformattedText
import com.exkor.kittyaddon.utils.WorldUtils
import com.exkor.kittyaddon.utils.location.LocationUtils
import com.exkor.kittyaddon.utils.render.world.RenderBatcher
import com.exkor.kittyaddon.utils.render.world.RenderContext
import net.fabricmc.fabric.api.client.event.lifecycle.v1.*
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.*
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.SkullBlockEntity

object EventDispatcher: ISelfInit, Shortcuts {
    private var invTitle: Component? = null
    private var invWindowId: Int? = null
    private var invSlotCount: Int? = 0
    private var invItems: MutableMap<Int, ItemStack>? = null

    override fun init() {
        LevelRenderEvents.COLLECT_SUBMITS.register { context ->
            EventBus.post(RenderWorldEvent(RenderContext(context)))
            RenderBatcher.flush(context.submitNodeCollector())
        }

        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register { _, _ -> EventBus.post(WorldChangeEvent) }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> EventBus.post(WorldChangeEvent) }

        ClientTickEvents.START_CLIENT_TICK.register { mc -> mc.level?.let { EventBus.post(TickEvent.Start) } }
        ClientTickEvents.END_CLIENT_TICK.register { mc -> mc.level?.let { EventBus.post(TickEvent.End) } }

        ClientLifecycleEvents.CLIENT_STARTED.register { EventBus.post(GameStartEvent) }
        ClientLifecycleEvents.CLIENT_STOPPING.register { EventBus.post(ShutdownEvent) }

        ClientEntityEvents.ENTITY_UNLOAD.register { entity, _ -> EventBus.post(EntityUnloadEvent(entity)) }

        register<MainThreadPacketReceivedEvent.Pre> {
            when (val packet = event.packet) {
                is ClientboundSystemChatPacket -> {
                    if (packet.overlay) return@register
                    if (EventBus.post(ChatMessageEvent(packet.content))) {
                        event.isCanceled = true
                    }
                }

            }
        }

        register<MainThreadPacketReceivedEvent.Post> {
            when (val packet = event.packet) {
                is ClientboundOpenScreenPacket -> {
                    resetInventory()

                    invWindowId = packet.containerId
                    invTitle = packet.title
                    invItems = mutableMapOf()
                    invSlotCount = when (packet.type) {
                        MenuType.GENERIC_9x1 -> 9
                        MenuType.GENERIC_9x2 -> 18
                        MenuType.GENERIC_9x3 -> 27
                        MenuType.GENERIC_9x4 -> 36
                        MenuType.GENERIC_9x5 -> 45
                        MenuType.GENERIC_9x6 -> 54
                        MenuType.GENERIC_3x3 -> 9
                        else -> return@register
                    }
                }

                is ClientboundContainerSetContentPacket -> {
                    if (packet.containerId != invWindowId) return@register
                    val slotCount = invSlotCount ?: return@register

                    for (i in packet.items.indices) {
                        if (i !in 0 until slotCount) continue
                        val item = player.containerMenu.items.getOrNull(i) ?: continue
                        invItems?.set(i, item)
                    }

                    checkInvAndPost(packet.items.lastIndex)
                }

                is ClientboundContainerSetSlotPacket -> {
                    if (packet.containerId != invWindowId) return@register
                    val slotCount = invSlotCount ?: return@register
                    if (packet.slot !in 0 until slotCount) return@register
                    val item = player.containerMenu.items.getOrNull(packet.slot) ?: return@register

                    invItems?.set(packet.slot, item)
                    checkInvAndPost(packet.slot)
                }

                is ClientboundContainerClosePacket -> {
                    if (packet.containerId == invWindowId) resetInventory()
                }
            }
        }
    }

    private fun resetInventory() {
        invWindowId = null
        invTitle = null
        invSlotCount = null
        invItems = null
    }

    private fun checkInvAndPost(lastIndex: Int) {
        val title = invTitle ?: return
        val winId = invWindowId ?: return
        val slotCount = invSlotCount ?: return
        if (lastIndex != slotCount - 1) return
        val items = invItems?.let(::HashMap) ?: return

        EventBus.post(ContainerFullyOpenedEvent(title, winId, slotCount, items))
        resetInventory()
    }
}