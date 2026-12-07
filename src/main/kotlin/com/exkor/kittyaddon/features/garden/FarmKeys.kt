package com.exkor.kittyaddon.features.garden

import com.exkor.kittyaddon.event.EventBus
import com.exkor.kittyaddon.event.impl.KeyboardEvent
import com.exkor.kittyaddon.event.impl.MouseClickEvent
import com.exkor.kittyaddon.features.Events
import com.exkor.kittyaddon.features.FmConfig
import com.exkor.kittyaddon.features.KittyMsg
import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import org.lwjgl.glfw.GLFW
import com.exkor.kittyaddon.features.garden.GardenSettings as S

/**
 * Farming controls, toggled with a key or /ka farmkeys (from Stray): swaps the Attack/Destroy and Jump bindings and
 * drops mouse sensitivity to the minimum. Optionally, tapping the swapped Attack/Destroy key latches breaking on until
 * it's tapped again. Everything is put back when toggled off, on a world change and on quit.
 */
object FarmKeys {
    lateinit var toggleKey: KeyMapping; private set
    var enabled = false; private set
    private var attackLatched = false
    // Presses of the swapped Attack key since the last tick: a quick tap can start and end between two ticks
    private var latchPresses = 0

    fun init() {
        toggleKey = KeyMappingHelper.registerKeyMapping(KeyMapping("Toggle Farm Keys", com.exkor.kittyaddon.compat.Mc.KEYBOARD,
            InputConstants.UNKNOWN.value, com.exkor.kittyaddon.features.Keybinds.category()))
        // A crash while on leaves the swapped controls in the options; the saved originals put them back on the next launch
        ClientLifecycleEvents.CLIENT_STARTED.register { mc -> if (S.gardenFarmKeysAttack.isNotEmpty()) restore(mc) }
        ClientLifecycleEvents.CLIENT_STOPPING.register { mc -> if (enabled) disable(mc, null) }
        Events.ON_WORLD_CHANGE.register { if (enabled) disable(Minecraft.getInstance(), "Farm keys off · world change"); false }
        // Leaving a world isn't a world change until the next one is joined
        ClientPlayConnectionEvents.DISCONNECT.register { _, mc -> if (enabled) disable(mc, null) }
        ClientTickEvents.END_CLIENT_TICK.register(::tick)
        EventBus.register<KeyboardEvent.KeyPressed> { if (event.action == GLFW.GLFW_PRESS) onPress(InputConstants.Type.KEYSYM, event.keyEvent.key()) }
        EventBus.register<MouseClickEvent> { if (event.action == GLFW.GLFW_PRESS) onPress(InputConstants.Type.MOUSE, event.button) }
    }

    fun toggle(): Int {
        val mc = Minecraft.getInstance()
        when {
            enabled -> disable(mc, "Farm keys off · controls and sensitivity restored")
            !S.gardenFarmKeys -> KittyMsg.send("§cFarm Keys is off in the menu (Farming).")
            else -> enable(mc)
        }
        return 1
    }

    private fun tick(mc: Minecraft) {
        while (toggleKey.consumeClick()) toggle()
        if (!enabled || !S.gardenFarmKeysLatch) { latchPresses = 0; return }
        if (latchPresses % 2 == 1) attackLatched = !attackLatched
        latchPresses = 0
        mc.options.keyAttack.setDown(attackLatched)
    }

    private fun onPress(type: InputConstants.Type, code: Int) {
        if (!enabled || !S.gardenFarmKeysLatch || Minecraft.getInstance().gui.screen() != null) return
        val key = InputConstants.getKey(Minecraft.getInstance().options.keyAttack.saveString())
        if (key.type == type && key.value == code) latchPresses++
    }

    private fun enable(mc: Minecraft) {
        val o = mc.options
        S.gardenFarmKeysAttack = o.keyAttack.saveString()
        S.gardenFarmKeysJump = o.keyJump.saveString()
        S.gardenFarmKeysSensitivity = o.sensitivity().get()
        attackLatched = false
        o.keyAttack.setDown(false)
        o.keyJump.setDown(false)
        o.keyAttack.setKey(InputConstants.getKey(S.gardenFarmKeysJump))
        o.keyJump.setKey(InputConstants.getKey(S.gardenFarmKeysAttack))
        if (S.gardenFarmKeysSens) o.sensitivity().set(0.0)
        KeyMapping.resetMapping()
        latchPresses = 0
        enabled = true
        // On disk now, so a crash can still put the controls back
        FmConfig.save()
        KittyMsg.send("Farm keys on · Attack and Jump swapped" + (if (S.gardenFarmKeysSens) " · sensitivity minimum" else "") +
            if (S.gardenFarmKeysLatch) " · tap Attack to latch breaking" else "")
    }

    private fun disable(mc: Minecraft, chat: String?) {
        restore(mc)
        enabled = false
        attackLatched = false
        latchPresses = 0
        if (chat != null) KittyMsg.send(chat)
    }

    /** Puts the saved controls and sensitivity back, and forgets them. */
    private fun restore(mc: Minecraft) {
        val o = mc.options
        if (S.gardenFarmKeysAttack.isEmpty()) return
        o.keyAttack.setDown(false)
        o.keyJump.setDown(false)
        o.keyAttack.setKey(InputConstants.getKey(S.gardenFarmKeysAttack))
        o.keyJump.setKey(InputConstants.getKey(S.gardenFarmKeysJump))
        if (S.gardenFarmKeysSensitivity >= 0) o.sensitivity().set(S.gardenFarmKeysSensitivity)
        KeyMapping.resetMapping()
        o.save()
        S.gardenFarmKeysAttack = ""
        S.gardenFarmKeysJump = ""
        S.gardenFarmKeysSensitivity = -1.0
        FmConfig.save()
    }
}
