package com.exkor.kittyaddon.menu

import com.exkor.kittyaddon.KittyClient.mc
import com.exkor.kittyaddon.config.ConfigHolder
import com.exkor.kittyaddon.config.types.*
import com.exkor.kittyaddon.features.FeatureManager
import com.exkor.kittyaddon.features.HudEditor
import com.exkor.kittyaddon.features.IFeatureScreen
import com.exkor.kittyaddon.ui.hud.HudElement
import com.exkor.kittyaddon.utils.GuiUtils
import com.mojang.blaze3d.platform.InputConstants
import java.awt.Color
import kotlin.math.min
import com.exkor.kittyaddon.features.Feature as AddonFeature
import com.exkor.kittyaddon.menu.KittyMenuScreen.Feature
import com.exkor.kittyaddon.menu.KittyMenuScreen.Setting

/** Menu cards and Edit HUD entries for the features under features/impl. */
object FeatureColumns {
    /** Every feature's menu card with its topic. */
    @JvmStatic
    fun cards(): List<Pair<String, Feature>> = FeatureManager.features.sortedBy { it.name }
        .map { MenuLayout.topicFor(it) to feature(it) }

    @JvmStatic
    fun describe(name: String): String? = FeatureManager.features.firstOrNull { it.name == name }?.description

    private fun feature(f: AddonFeature): Feature {
        val item = Feature(f.name, { f.enabled }, { if (it != f.enabled) f.toggle() })
        if (f is IFeatureScreen) item.sub.add(KittyMenuScreen.ButtonSetting("Open", "", { "Open" }) { GuiUtils.setScreen(f.createScreen()) })
        var section: String? = null
        for (holder in f.configSettings) {
            if (holder.section != null && holder.section != section) {
                section = holder.section
                item.sub.add(KittyMenuScreen.SubcategoryHeader(section!!))
            }
            item.sub.addAll(settings(holder))
        }
        return item
    }

    private fun settings(h: ConfigHolder<*>): List<Setting> {
        val desc = h.description.orEmpty()
        val out: List<Setting> = when (h) {
            is ToggleSetting -> listOf(KittyMenuScreen.ToggleSetting(h.name, desc, { h.value }, { h.value = it }))
            is SliderSetting<*> -> listOf(slider(h, desc))
            is DropdownSetting -> listOf(KittyMenuScreen.DropdownSetting(h.name, desc, h.options.toTypedArray(),
                { h.options.getOrElse(h.value) { h.options.first() } }, { h.value = h.options.indexOf(it).coerceAtLeast(0) }))
            is ColorSetting -> listOf(KittyMenuScreen.ColorPickerSetting(h.name, desc, { h.value.rgb }, { h.value = Color(it, true) }, h.defaultValue.rgb, h.withAlpha))
            is TextInputSetting -> listOf(KittyMenuScreen.InputSetting(h.name, desc, { h.value }, { h.value = it }))
            is ButtonSetting -> listOf(KittyMenuScreen.ButtonSetting(h.name, desc, { "Run" }) { h() })
            is KeybindSetting -> listOf(Keybind(h, desc))
            is SoundSetting -> listOf(KittyMenuScreen.SoundSearchSetting(h.name, desc, { h.value.location.toString() },
                { v -> net.minecraft.resources.Identifier.tryParse(v)?.let(SoundSetting::getSound)?.let { h.value = it.value() } }))
            is MultiCheckboxSetting -> h.value.keys.map { key ->
                KittyMenuScreen.ToggleSetting(key, desc, { h.value[key] == true }, { h.value[key] = it; h.changeListener?.invoke(h.value) })
            }
            is UnitSetting -> listOf(KittyMenuScreen.SubcategoryHeader(h.name))
            else -> emptyList() // List and map settings hold data (waypoints, blacklists), not options
        }
        return out.onEach { s -> s.gatedBy { h.visibility() } }
    }

    @Suppress("UNCHECKED_CAST")
    private fun slider(h: SliderSetting<*>, desc: String): Setting {
        val step = h.step
        if (step is Int || step is Long) {
            val s = h as SliderSetting<Number>
            return KittyMenuScreen.SliderIntSetting(h.name, desc, { s.value.toInt() }, { s.value = s.snapToStep(it.toDouble()) },
                h.min.toInt(), h.max.toInt(), maxOf(step.toInt(), 1))
        }
        val s = h as SliderSetting<Number>
        return KittyMenuScreen.SliderDoubleSetting(h.name, desc, { s.value.toDouble() }, { s.value = s.snapToStep(it) },
            h.min.toDouble(), h.max.toDouble())
    }

    /** One of these features' keybinds; Escape clears it. */
    private class Keybind(private val h: KeybindSetting, desc: String) : KittyMenuScreen.KeybindSetting(h.name, desc, { null }) {
        override fun keyName() = if (h.value == InputConstants.UNKNOWN.value) "Not Bound" else h.displayName()

        override fun applyKey(key: InputConstants.Key) {
            h.isMouse = key.type == InputConstants.Type.MOUSE
            h.value = key.value
            capturing = false
        }
    }

    // HUD elements lay themselves out in a 960x540 space scaled to fit the window; the editor works in GUI pixels
    private fun hudScale() = min(mc.window.guiScaledWidth / 960f, mc.window.guiScaledHeight / 540f)

    /** Puts every HUD element in Edit HUD, previewed with its example content. */
    @JvmStatic
    fun registerHuds() = FeatureManager.hudElements.forEach(::registerHud)

    private fun registerHud(el: HudElement) {
        fun offset() = if (el.centered()) el.width * el.scale / 2f else 0f
        HudEditor.register(el.name,
            { ((el.x - offset()) * hudScale()).toInt() }, { el.x = it / hudScale() + offset() },
            { (el.y * hudScale()).toInt() }, { el.y = it / hudScale() },
            { (el.width * el.scale * hudScale()).toInt() }, { (el.height * el.scale * hudScale()).toInt() },
            { el.scale.toDouble() }, { el.scale = it.toFloat() }, { el.toggle },
        ) { ctx ->
            ctx.pose().pushMatrix()
            ctx.pose().scale(hudScale(), hudScale())
            el.renderElement(ctx, true)
            ctx.pose().popMatrix()
        }
    }
}
