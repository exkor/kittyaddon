package com.exkor.kittyaddon.features

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents

/** Starts the island features (mining, rift, kuudra, diana, garden) and gives the menu their columns. */
object Features {
    @JvmStatic
    fun init() {
        FmConfig.register(com.exkor.kittyaddon.features.mining.MiningSettings, com.exkor.kittyaddon.features.rift.RiftSettings,
            com.exkor.kittyaddon.features.kuudra.KuudraSettings, com.exkor.kittyaddon.features.diana.DianaSettings,
            com.exkor.kittyaddon.features.garden.GardenSettings, com.exkor.kittyaddon.features.garden.GardenExtraSettings,
            com.exkor.kittyaddon.features.garden.GardenMilestoneSettings)
        RenderingEvents.init()
        com.exkor.kittyaddon.features.other.TrackerResetButton.init()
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
            com.exkor.kittyaddon.features.diana.DianaSoundMute.shouldMute(p.sound.value(), p.pitch, p.x, p.y, p.z)
        }

        com.exkor.kittyaddon.features.mining.Mining.init()
        com.exkor.kittyaddon.features.rift.Rift.init()
        com.exkor.kittyaddon.features.kuudra.Kuudra.init()
        com.exkor.kittyaddon.features.diana.Diana.init()
        com.exkor.kittyaddon.features.garden.Garden.init()
        com.exkor.kittyaddon.features.slayer.SlayerProfit.init()
        net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback.EVENT.register { d, _ ->
            for (sub in listOf(com.exkor.kittyaddon.features.diana.Diana.command(), com.exkor.kittyaddon.features.diana.DianaTracker.command(),
                    com.exkor.kittyaddon.features.diana.CrownOfAvarice.command()))
                d.register(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("kittyaddon").then(sub))
        }
        // Visitor shopping list beside the Bazaar
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen is net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<*>) {
                net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.afterExtract(screen).register { s, ctx, _, _, _ ->
                    try { com.exkor.kittyaddon.features.garden.Visitors.renderShopping(ctx, s as net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<*>) }
                    catch (t: Throwable) { com.exkor.kittyaddon.KittyAddon.LOGGER.warn("Shopping list failed", t) }
                }
            }
        }
    }

    /** Outline color (RGB) these features want on an entity, or -1. Makes it glow too. */
    @JvmStatic
    fun outlineColor(entity: net.minecraft.world.entity.Entity): Int {
        val rare = com.exkor.kittyaddon.features.diana.RareMobs.glowColor(entity)
        return if (rare != net.minecraft.client.renderer.entity.state.EntityRenderState.NO_OUTLINE) rare and 0xFFFFFF else -1
    }

    /** True mutes a sound the client is about to play (Garden hoe sounds). */
    @JvmStatic
    fun muteSound(instance: net.minecraft.client.resources.sounds.SoundInstance): Boolean =
        com.exkor.kittyaddon.features.garden.GardenLevels.muteSound(instance)

    /** Menu columns for these features, in sidebar order. */
    @JvmStatic
    fun columns(): List<com.exkor.kittyaddon.menu.KittyMenuScreen.Column> = listOf(
        com.exkor.kittyaddon.features.mining.MiningMenu.column(),
        com.exkor.kittyaddon.features.rift.RiftMenu.column(),
        com.exkor.kittyaddon.features.kuudra.KuudraMenu.column(),
        com.exkor.kittyaddon.features.diana.DianaMenu.column(),
        com.exkor.kittyaddon.features.garden.GardenMenu.column(),
    )

    @JvmStatic
    fun describe(name: String): String? = com.exkor.kittyaddon.features.mining.MiningMenu.describe(name)
        ?: com.exkor.kittyaddon.features.rift.RiftMenu.describe(name)
        ?: com.exkor.kittyaddon.features.kuudra.KuudraMenu.describe(name)
        ?: com.exkor.kittyaddon.features.diana.DianaMenu.describe(name)
        ?: com.exkor.kittyaddon.features.garden.GardenMenu.describe(name)
}
