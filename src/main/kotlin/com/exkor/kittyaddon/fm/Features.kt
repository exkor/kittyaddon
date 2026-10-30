package com.exkor.kittyaddon.fm

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents

/** Starts the features adapted from FishMod and gives the menu their columns. */
object Features {
    @JvmStatic
    fun init() {
        FmConfig.register(com.exkor.kittyaddon.fm.mining.MiningSettings, com.exkor.kittyaddon.fm.rift.RiftSettings,
            com.exkor.kittyaddon.fm.kuudra.KuudraSettings, com.exkor.kittyaddon.fm.diana.DianaSettings)
        RenderingEvents.init()
        com.exkor.kittyaddon.fm.other.TrackerResetButton.init()
        ClientTickEvents.END_CLIENT_TICK.register { mc ->
            if (mc.player == null) return@register
            Location.update()
            ChatQueue.tick()
            Scheduler.tick()
        }
        ClientReceiveMessageEvents.GAME.register { text, overlay -> if (!overlay) Events.gameMessage(text) }
        ClientPlayConnectionEvents.JOIN.register { _, _, _ -> Events.worldChange() }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> FmConfig.save() }

        Events.ON_SOUND_PACKET.register { p ->
            com.exkor.kittyaddon.fm.diana.DianaSoundMute.shouldMute(p.sound.value(), p.pitch, p.x, p.y, p.z)
        }

        com.exkor.kittyaddon.fm.mining.Mining.init()
        com.exkor.kittyaddon.fm.rift.Rift.init()
        com.exkor.kittyaddon.fm.kuudra.Kuudra.init()
        com.exkor.kittyaddon.fm.diana.Diana.init()
    }

    /** Outline color (RGB) these features want on an entity, or -1. Makes it glow too. */
    @JvmStatic
    fun outlineColor(entity: net.minecraft.world.entity.Entity): Int {
        val rare = com.exkor.kittyaddon.fm.diana.RareMobs.glowColor(entity)
        return if (rare != net.minecraft.client.renderer.entity.state.EntityRenderState.NO_OUTLINE) rare and 0xFFFFFF else -1
    }

    /** Menu columns for these features, in sidebar order. */
    @JvmStatic
    fun columns(): List<com.exkor.kittyaddon.fishgui.KittyMenuScreen.Column> = listOf(
        com.exkor.kittyaddon.fm.mining.MiningMenu.column(),
        com.exkor.kittyaddon.fm.rift.RiftMenu.column(),
        com.exkor.kittyaddon.fm.kuudra.KuudraMenu.column(),
        com.exkor.kittyaddon.fm.diana.DianaMenu.column(),
    )

    @JvmStatic
    fun describe(name: String): String? = com.exkor.kittyaddon.fm.mining.MiningMenu.describe(name)
        ?: com.exkor.kittyaddon.fm.rift.RiftMenu.describe(name)
        ?: com.exkor.kittyaddon.fm.kuudra.KuudraMenu.describe(name)
        ?: com.exkor.kittyaddon.fm.diana.DianaMenu.describe(name)
}
