package com.exkor.kittyaddon.fishgui

import com.exkor.kittyaddon.config.KittyConfig

/** The menu's own look settings, stored in KittyConfig (FishMod keeps these in its FishSettings). */
object FishSettings {
    private val c get() = KittyConfig.get()

    var fmColumnOrder: String get() = c.fmColumnOrder; set(v) { c.fmColumnOrder = v }
    var fmFoldedColumns: String get() = c.fmFoldedColumns; set(v) { c.fmFoldedColumns = v }
    var fmAnimations: Boolean get() = c.fmAnimations; set(v) { c.fmAnimations = v }
    var fmBgPreset: String get() = c.fmBgPreset; set(v) { c.fmBgPreset = v }
    var fmBgCustomColor: Int get() = c.fmBgCustomColor; set(v) { c.fmBgCustomColor = v }
    var fmBgAlpha: Int get() = c.fmBgAlpha; set(v) { c.fmBgAlpha = v }
    var fmDropDurationMs: Int get() = c.fmDropDurationMs; set(v) { c.fmDropDurationMs = v }
    var fmStaggerDelayMs: Int get() = c.fmStaggerDelayMs; set(v) { c.fmStaggerDelayMs = v }
    var fmExitStyle: String get() = c.fmExitStyle; set(v) { c.fmExitStyle = v }
    var fmButtonColor: Int get() = c.fmButtonColor; set(v) { c.fmButtonColor = v }
    var fmButtonAlpha: Int get() = c.fmButtonAlpha; set(v) { c.fmButtonAlpha = v }
    var fmRowColor: Int get() = c.fmRowColor; set(v) { c.fmRowColor = v }
    var fmRowAlpha: Int get() = c.fmRowAlpha; set(v) { c.fmRowAlpha = v }
    var fmRowBgAlpha: Int get() = c.fmRowBgAlpha; set(v) { c.fmRowBgAlpha = v }
    var guiScaleMain: Int get() = c.guiScaleMain; set(v) { c.guiScaleMain = v }
}
