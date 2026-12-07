package com.exkor.kittyaddon.features

import com.exkor.kittyaddon.KittyClient

interface Shortcuts {
    val Shortcuts.mc get() = KittyClient.mc
    val Shortcuts.scope get() = KittyClient.scope
    val Shortcuts.player get() = requireNotNull(mc.player) { "tried to access player before it was loaded" }
    val Shortcuts.level get() = requireNotNull(mc.level) { "tried to access level before world was loaded" }
    val Shortcuts.gameMode get() = requireNotNull(mc.gameMode) { "mc.gameMode is null" }
}