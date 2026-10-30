// Adapted from FishMod (github.com/Redfish247/FishModDungeons, CC0 1.0)
package com.exkor.kittyaddon.fishgui

import net.minecraft.client.Minecraft

object UiScale {
    private const val REFERENCE_GUI_SCALE = 2.0
    private const val FLAT_SHRINK = 0.77f

    private const val SIBLING_ENLARGE = 1.30f

    fun factor(): Float {
        val guiScale = Minecraft.getInstance().window.guiScale
        if (guiScale <= 0) FishDiag.fail("UiScale.1", "window guiScale is $guiScale, UI scale will be infinite")
        val compensation = (REFERENCE_GUI_SCALE / guiScale).coerceAtMost(1.0)
        val base = (compensation * FLAT_SHRINK).toFloat()
        return (if (isSiblingScreen()) base * SIBLING_ENLARGE else base) * userScale()
    }

    @JvmStatic
    fun userScale(screen: net.minecraft.client.gui.screens.Screen? = Minecraft.getInstance().gui.screen()): Float {
        if (screen !is KittyMenuScreen) return 1f
        return FishSettings.guiScaleMain.coerceIn(50, 150) / 100f
    }

    private fun isSiblingScreen(): Boolean {
        val s = Minecraft.getInstance().gui.screen() ?: return false
        return s is HasUiOverlay && s !is KittyMenuScreen
    }

    fun vx(real: Number): Int = (real.toDouble() / factor()).toInt()
}
