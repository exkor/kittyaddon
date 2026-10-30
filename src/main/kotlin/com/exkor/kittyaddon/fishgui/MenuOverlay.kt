package com.exkor.kittyaddon.fishgui

import net.minecraft.client.Minecraft

/** Called after vanilla's GUI pass; lets the open menu screen paint its vector layer on top. */
object MenuOverlay {
    @JvmStatic
    fun paint() {
        try {
            (Minecraft.getInstance().gui.screen() as? HasUiOverlay)?.paintUiOverlay()
        } catch (t: Throwable) {
            FishDiag.fail("MenuOverlay.1", "menu paint failed", t)
        }
    }
}
