package com.exkor.kittyaddon.ui.clickgui

import com.terraformersmc.modmenu.api.ConfigScreenFactory
import com.terraformersmc.modmenu.api.ModMenuApi

/**
 * @see resources/fabric.mod.json5
 */
@Suppress("unused")
class ModMenuIntegration: ModMenuApi {
    override fun getModConfigScreenFactory(): ConfigScreenFactory<*> {
        return ConfigScreenFactory { com.exkor.kittyaddon.menu.KittyMenuScreen() }
    }
}