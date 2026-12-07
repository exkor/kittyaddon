package com.exkor.kittyaddon

import com.exkor.kittyaddon.event.EventBus
import com.exkor.kittyaddon.event.impl.DungeonEvent
import com.exkor.kittyaddon.kitty.Kitty
import com.exkor.kittyaddon.init.ClassGraphInitializer
import com.exkor.kittyaddon.utils.render.ItemRenderer
import kotlinx.coroutines.*
import me.owdding.dfu.item.MeowddingItemDfu
import net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import org.slf4j.LoggerFactory

// Shared runtime for the feature framework (settings, events, HUD elements)
object KittyClient {
    const val MOD_ID = "kittyaddon"
    const val MOD_NAME = "KittyAddon"
    /** Version the data API knows these features by. */
    const val MOD_VERSION = "1.3.4"
    const val CONFIG_DIR = "kittyaddon"
    val PREFIX: Component by lazy { Component.literal("§d[KittyAddon]§r") }

    val scope = CoroutineScope(Dispatchers.Default + SupervisorJob() + CoroutineName(MOD_NAME))

    @JvmField val logger = LoggerFactory.getLogger(MOD_NAME)
    @JvmStatic val mc by lazy { Minecraft.getInstance() }
    @JvmField var isLoaded = false

    @JvmField var isCheat = true

    val availableDebugFlags = mutableSetOf<String>()
    val debugFlags = object: LinkedHashSet<String>() {
        override fun contains(o: String): Boolean {
            availableDebugFlags.add(o)
            return super.contains(o)
        }
    }

    @JvmStatic
    fun init() {
        PictureInPictureRendererRegistry.register { ItemRenderer() }
        MeowddingItemDfu.load()

        ClassGraphInitializer().initAll()
        // The cat reacts to dungeon deaths and counts finished runs (posted off-thread, so hop back onto the client)
        EventBus.listener<DungeonEvent.PlayerDeathEvent> {
            val you = event.name == mc.user.name
            mc.execute { Kitty.onDungeonDeath(you) }
        }.register()
        EventBus.listener<DungeonEvent.RunEndedEvent> { mc.execute(Kitty::onDungeonRunEnded) }.register()
        isLoaded = true
    }
}