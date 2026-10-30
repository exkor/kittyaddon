package com.exkor.kittyaddon.fm

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents

/** Starts the features adapted from FishMod and gives the menu their columns. */
object Features {
    @JvmStatic
    fun init() {
        FmConfig.register(com.exkor.kittyaddon.fm.mining.MiningSettings)
        RenderingEvents.init()
        ClientTickEvents.END_CLIENT_TICK.register { mc ->
            if (mc.player == null) return@register
            Location.update()
            ChatQueue.tick()
        }
        ClientReceiveMessageEvents.GAME.register { text, overlay -> if (!overlay) Events.gameMessage(text) }
        ClientPlayConnectionEvents.JOIN.register { _, _, _ -> Events.worldChange() }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> FmConfig.save() }

        com.exkor.kittyaddon.fm.mining.Mining.init()
    }

    /** Menu columns for these features, in sidebar order. */
    @JvmStatic
    fun columns(): List<com.exkor.kittyaddon.fishgui.KittyMenuScreen.Column> = listOf(
        com.exkor.kittyaddon.fm.mining.MiningMenu.column(),
    )

    @JvmStatic
    fun describe(name: String): String? = com.exkor.kittyaddon.fm.mining.MiningMenu.describe(name)
}
