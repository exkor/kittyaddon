package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.menu.KittyUiScreen
import com.exkor.kittyaddon.menu.ScreenTheme
import com.exkor.kittyaddon.menu.UiRecorder
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.TooltipFlag
import kotlin.math.max
import kotlin.math.min
import com.exkor.kittyaddon.features.impl.misc.ItemCustomizer as IC

/** Popups the customize screen opens; each goes back to it when closed. */
abstract class CustomizePopup(title: String, parent: Screen) : KittyUiScreen(title, parent) {
    protected var scroll = 0
    protected var maxScroll = 0

    override fun onDone() = close()
    protected fun close() = minecraft.gui.setScreen(parent)

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        scroll = (scroll - (verticalAmount * 20).toInt()).coerceIn(0, maxScroll)
        return true
    }

    protected fun cancelFooter(label: String = "Cancel") {
        val fy = footerLine()
        button(label, px + pw - 14 - 72, fy + 6, 72, 20, primary = true) { close() }
    }
}

/** Hypixel's dyes (from the NEU repo), solid and animated, as Skyblocker's "Choose a Dye". */
class DyeSelectPopup(parent: Screen, private val onPick: (Picked) -> Unit) : CustomizePopup("Choose a Dye", parent) {
    sealed class Picked {
        class Solid(val color: Int) : Picked()
        class Animated(val colors: List<Int>) : Picked()
    }

    override fun panelSize() = 360 to 340

    override fun init() {
        super.init()
        IC.loadRepo()
    }

    private fun dyeName(id: String) = CustomizeScreen.title(id.removePrefix("DYE_")) + " Dye"

    override fun draw(ctx: GuiGraphicsExtractor) {
        header("Choose a Dye", "Hypixel's dyes. Picking one replaces the piece's colour.")
        cancelFooter()
        val x = px + 14; val top = py + HEADER_H + 8
        val w = pw - 28; val h = py + ph - FOOTER_H - 6 - top
        val static = IC.staticDyes.entries.sortedBy { it.key }
        val animated = IC.animatedDyes.entries.filter { !it.key.startsWith("FAIRY") }.sortedBy { it.key }
        if (static.isEmpty() && animated.isEmpty()) { text("Loading dyes...", x.toFloat(), top + 4f, 7.5f, DIM); return }
        pushClip(ctx, x, top, w, h)
        var y = top - scroll
        text("-- Static Dyes --", x + (w - tw("-- Static Dyes --", 7.5f)) / 2f, y + 2f, 7.5f, ACCENT)
        y += 16
        for ((id, color) in static) {
            row(x, y, w, dyeName(id)) { onPick(Picked.Solid(color)); close() }
            UiRecorder.fillRoundedRect(x + 4f, y + 3f, 30f, 12f, 3f, color or 0xFF000000.toInt())
            y += 20
        }
        y += 10
        text("-- Animated Dyes --", x + (w - tw("-- Animated Dyes --", 7.5f)) / 2f, y + 2f, 7.5f, ACCENT)
        y += 16
        for ((id, colors) in animated) {
            row(x, y, w, dyeName(id)) { onPick(Picked.Animated(colors)); close() }
            // The colours sliding by, as the dye animates
            val (keys, back) = IC.keysFor(colors)
            val c = IC.animated(IC.Anim(keys, back, 0f, 4f))
            UiRecorder.fillRoundedRect(x + 4f, y + 3f, 30f, 12f, 3f, c or 0xFF000000.toInt())
            y += 20
        }
        popClip(ctx)
        maxScroll = max(0, y + scroll - (top + h))
    }

    private fun row(x: Int, y: Int, w: Int, label: String, action: () -> Unit) {
        val hov = inside(x, y, w, 18)
        ScreenTheme.nRoundedRectRing(x, y, w, 18, 5, 1, if (hov) ROW_HOVER else FIELD_BG, if (hov) ACCENT else FIELD_BORDER)
        text(label, x + 42f, y + 5.5f, 7.5f, TEXT)
        hit(x, y, w, 18, action = action)
    }
}

/** Any of your items with a uuid, laid out like the inventory with the armor on top. */
class ItemSelectPopup(parent: Screen, private val onPick: (ItemStack) -> Unit) : CustomizePopup("Select Item", parent) {
    override fun panelSize() = 220 to 200

    override fun draw(ctx: GuiGraphicsExtractor) {
        header("Select Item", "Items without a uuid can't be customized.")
        cancelFooter()
        val p = minecraft.player ?: return
        val x = px + (pw - 9 * 20) / 2
        var y = py + HEADER_H + 8
        val armor = listOf(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET).map { p.getItemBySlot(it) }
        grid(ctx, armor, x, y)
        y += 26
        grid(ctx, (9 until 36).map { p.inventory.getItem(it) }, x, y)
        y += 3 * 20 + 6
        grid(ctx, (0 until 9).map { p.inventory.getItem(it) }, x, y)
    }

    private fun grid(ctx: GuiGraphicsExtractor, stacks: List<ItemStack>, x: Int, y: Int) {
        for ((i, s) in stacks.withIndex()) {
            val sx = x + (i % 9) * 20; val sy = y + (i / 9) * 20
            val ok = IC.uuid(s).isNotEmpty()
            val hov = inside(sx, sy, 18, 18)
            ScreenTheme.roundedRect(ctx, sx, sy, 18, 18, 3, if (hov && ok) 0xFF3A4150.toInt() else SLOT_BG)
            if (s.isEmpty) continue
            ctx.item(s, sx + 1, sy + 1)
            if (!ok) ctx.fill(sx + 1, sy + 1, sx + 17, sy + 17, 0x99101318.toInt())
            if (hov) tip(s.getTooltipLines(Item.TooltipContext.of(minecraft.level!!), minecraft.player, TooltipFlag.Default.NORMAL))
            if (ok) hit(sx, sy, 18, 18) { onPick(s); close() }
        }
    }
}

/** Every item model, searchable, as Skyblocker's model picker. */
class ModelSelectPopup(parent: Screen, private val onPick: (Identifier) -> Unit) : CustomizePopup("Select Model", parent) {
    private val search = field("", 64) { scroll = 0 }
    private val icons = HashMap<Identifier, ItemStack>()
    private val all = BuiltInRegistries.ITEM.keySet().filter { it != BuiltInRegistries.ITEM.getKey(Items.AIR) }.sortedBy { it.toString() }

    override fun panelSize() = 400 to 320

    override fun init() {
        super.init()
        setFocus(search)
    }

    // An icon drawn with just the model swapped in
    private fun icon(id: Identifier) = icons.getOrPut(id) {
        ItemStack(Items.CAT_SPAWN_EGG.builtInRegistryHolder(), 1, DataComponentPatch.builder().set(DataComponents.ITEM_MODEL, id).build())
    }

    override fun draw(ctx: GuiGraphicsExtractor) {
        header("Select Model", "The item will be drawn as the one you pick.")
        cancelFooter()
        val x = px + 14; var y = py + HEADER_H + 8
        val w = pw - 28
        drawField(search, x, y, w, 18, "Search models...")
        y += 24
        val h = py + ph - FOOTER_H - 6 - y
        val q = search.value.trim().replace(' ', '_').lowercase()
        val shown = if (q.isEmpty()) all else all.filter { q in it.toString() }
        val cols = max(1, w / 22)
        maxScroll = max(0, ((shown.size + cols - 1) / cols) * 22 - h)
        scroll = scroll.coerceIn(0, maxScroll)
        pushClip(ctx, x, y, w, h)
        val first = scroll / 22 * cols
        val last = min(shown.size, first + (h / 22 + 2) * cols)
        for (i in first until last) {
            val id = shown[i]
            val bx = x + (i % cols) * 22; val by = y + (i / cols) * 22 - scroll
            val hov = inside(bx, by, 20, 20)
            ScreenTheme.roundedRect(ctx, bx, by, 20, 20, 3, if (hov) 0xFF3A4150.toInt() else SLOT_BG)
            ctx.item(icon(id), bx + 2, by + 2)
            if (hov) tip(id.toString())
            hit(bx, by, 20, 20) { onPick(id); close() }
        }
        popClip(ctx)
    }
}

/** A colour, or a gradient's two, for the name editor. */
class ColorPopup(parent: Screen, private val gradient: Boolean, private val onPick: (Int, Int) -> Unit) : CustomizePopup(if (gradient) "Gradient" else "Custom Color", parent) {
    private var a = 0xFF5555
    private var b = 0x5555FF
    private val pa = Picker({ a }) { c, _ -> a = c }
    private val pb = Picker({ b }) { c, _ -> b = c }

    override fun panelSize() = (if (gradient) 330 else 190) to 200

    override fun draw(ctx: GuiGraphicsExtractor) {
        header(if (gradient) "Gradient" else "Custom Color", if (gradient) "Fades the selected text from one colour to the other." else "Colours the selected text.")
        val fy = footerLine()
        button("Done", px + pw - 14 - 72, fy + 6, 72, 20, primary = true) { onPick(a, b); close() }
        button("Cancel", px + pw - 14 - 72 - 8 - 72, fy + 6, 72, 20) { close() }
        val y = py + HEADER_H + 10
        val x = px + 14
        if (gradient) text("Gradient Start", x.toFloat(), y.toFloat(), 7f, SUB)
        val sq = 50
        pa.drawSquare(x, y + 12, sq)
        pa.drawHex(x, y + 12 + sq + 14, sq * 2)
        if (gradient) {
            val x2 = x + sq * 2 + 30
            text("Gradient End", x2.toFloat(), y.toFloat(), 7f, SUB)
            pb.drawSquare(x2, y + 12, sq)
            pb.drawHex(x2, y + 12 + sq + 14, sq * 2)
            // The fade between them
            val gy = y + 12 + sq + 36
            val steps = 24
            val gw = x2 + sq * 2 - x
            for (i in 0 until steps) UiRecorder.fillRectHGradient(x + gw * i / steps.toFloat(), gy.toFloat(), gw / steps.toFloat() + 0.5f, 8f,
                IC.mix(a, b, i / steps.toFloat()) or 0xFF000000.toInt(), IC.mix(a, b, (i + 1) / steps.toFloat()) or 0xFF000000.toInt())
        }
    }
}
