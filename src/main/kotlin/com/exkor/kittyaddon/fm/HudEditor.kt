// HUD positions for features adapted from FishMod (CC0 1.0). FishMod's own editor is a big screen of its own; this one
// shows every registered HUD as a box: drag to move, scroll to resize, right click to reset.
package com.exkor.kittyaddon.fm

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

object FishHudEditor {
    class Hud(
        val name: String, val gx: () -> Int, val sx: (Int) -> Unit, val gy: () -> Int, val sy: (Int) -> Unit,
        val w: Int, val h: Int, val gs: () -> Double, val ss: (Double) -> Unit, val on: () -> Boolean,
    ) {
        // Read when the editor first opens: some HUDs work their position out from the window, which doesn't exist yet at startup
        var defaultX = 0; var defaultY = 0
        private var captured = false
        fun captureDefaults() { if (!captured) { captured = true; defaultX = gx(); defaultY = gy() } }
    }

    @JvmField val huds = ArrayList<Hud>()

    @JvmStatic fun register(name: String, gx: () -> Int, sx: (Int) -> Unit, gy: () -> Int, sy: (Int) -> Unit,
            w: Int, h: Int, gs: () -> Double, ss: (Double) -> Unit, on: () -> Boolean) {
        huds += Hud(name, gx, sx, gy, sy, w, h, gs, ss, on)
    }

    @JvmStatic fun isOpen(): Boolean = Minecraft.getInstance().gui.screen() is EditorScreen

    @JvmStatic fun open(parent: Screen?) { Minecraft.getInstance().gui.setScreen(EditorScreen(parent)) }

    class EditorScreen(private val parent: Screen?) : Screen(Component.literal("Edit HUD")) {
        private var dragging: Hud? = null
        private var grabX = 0
        private var grabY = 0

        override fun isPauseScreen() = false

        override fun init() { huds.forEach { it.captureDefaults() } }

        private fun box(h: Hud): IntArray {
            val s = h.gs()
            return intArrayOf(h.gx(), h.gy(), (h.w * s).toInt(), (h.h * s).toInt())
        }

        override fun extractRenderState(ctx: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
            ctx.centeredText(font, "Drag to move · Scroll to resize · Right click to reset · Esc when done", width / 2, 8, -1)
            for (h in huds) {
                val (x, y, w, bh) = box(h).let { listOf(it[0], it[1], it[2], it[3]) }
                val hover = mouseX in x until x + w && mouseY in y until y + bh
                ctx.fill(x, y, x + w, y + bh, if (hover || h === dragging) 0x70FF5FA8 else 0x50000000)
                ctx.outline(x, y, w, bh, if (h.on()) 0xFFFF5FA8.toInt() else 0xFF707070.toInt())
                ctx.text(font, h.name, x + 3, y + 3, if (h.on()) -1 else 0xFFA0A0A0.toInt(), true)
            }
            super.extractRenderState(ctx, mouseX, mouseY, delta)
        }

        private fun at(mx: Double, my: Double): Hud? = huds.lastOrNull { val b = box(it); mx >= b[0] && mx < b[0] + b[2] && my >= b[1] && my < b[1] + b[3] }

        override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
            val h = at(event.x(), event.y()) ?: return super.mouseClicked(event, doubleClick)
            if (event.button() == 1) { h.sx(h.defaultX); h.sy(h.defaultY); h.ss(1.0); return true }
            dragging = h
            grabX = event.x().toInt() - h.gx()
            grabY = event.y().toInt() - h.gy()
            return true
        }

        override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
            val h = dragging ?: return super.mouseDragged(event, dx, dy)
            h.sx((event.x().toInt() - grabX).coerceIn(0, width - 10))
            h.sy((event.y().toInt() - grabY).coerceIn(0, height - 10))
            return true
        }

        override fun mouseReleased(event: MouseButtonEvent): Boolean { dragging = null; return super.mouseReleased(event) }

        override fun mouseScrolled(mx: Double, my: Double, sx: Double, sy: Double): Boolean {
            val h = at(mx, my) ?: return true
            h.ss((h.gs() + sy * 0.1).coerceIn(0.5, 3.0))
            return true
        }

        override fun onClose() {
            FmConfig.save()
            minecraft.gui.setScreen(parent)
        }
    }
}
