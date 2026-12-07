package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.config.types.KeybindSetting
import com.exkor.kittyaddon.event.impl.TickEvent
import com.exkor.kittyaddon.features.Feature

/**
 * Keeps the sprint key held for you, so you sprint whenever you walk forward. The toggle key pauses and resumes it
 * without opening the menu. It's the same as holding the key yourself, so the game decides when you can sprint.
 */
object ToggleSprint: Feature("Sprints for you whenever you walk forward, so you don't have to hold the sprint key.", name = "Toggle Sprint") {
    private val toggleKey by KeybindSetting("Toggle Key").withDescription("Pauses or resumes it without opening the menu.")

    private var paused = false
    // Whether we're the ones holding the key, so turning it off only lets go of what we pressed
    private var holding = false

    override fun init() {
        register<TickEvent.Start> {
            if (mc.gui.screen() == null && toggleKey.isPressed()) paused = ! paused
            if (paused || mc.player == null) release()
            else {
                mc.options.keySprint.setDown(true)
                holding = true
            }
        }
    }

    override fun onDisable() {
        super.onDisable()
        release()
    }

    private fun release() {
        if (! holding) return
        mc.options.keySprint.setDown(false)
        holding = false
    }
}
