package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.menu.KittyUiScreen
import com.exkor.kittyaddon.menu.ScreenTheme
import com.exkor.kittyaddon.menu.UiRecorder
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.ChatFormatting
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.tags.ItemTags
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.DyedItemColor
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.max
import kotlin.math.min
import com.exkor.kittyaddon.features.impl.misc.ItemCustomizer as IC

/**
 * "Customize Your Gear", laid out as Skyblocker's: an Armor tab (your player, the worn pieces, then the helmet's skin or
 * the piece's model, trim and dye), an Item tab (any item's glint, model and rich text name) and a Cape tab (a cape
 * painted from colours, which Cosmetics Sync shares). Changes show as they're made; Cancel puts back everything from
 * when the editor opened.
 */
class CustomizeScreen(parent: Screen?, startTab: Int) : KittyUiScreen("Customize Your Gear", parent) {

    companion object {
        private val ARMOR = listOf(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)
        private const val PLAYER_W = 84
        private const val PAD = 10
        private const val CELL = 20
        private val BARRIER = ItemStack(Items.BARRIER)
        private val FORMATS = listOf("B" to ChatFormatting.BOLD, "I" to ChatFormatting.ITALIC, "U" to ChatFormatting.UNDERLINE,
            "S" to ChatFormatting.STRIKETHROUGH, "|||" to ChatFormatting.OBFUSCATED)

        fun title(id: String) = id.replace('_', ' ').lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
    }

    private val snapshot = IC.snapshot()
    private val capeSnapshot = CosmeticsSync.cape()?.copy()
    private val player = minecraft.player
    private var tab = startTab

    // Armor tab
    private var piece = 0
    private var headSearch = field("", 64) { headScroll = 0 }
    private var headScroll = 0; private var headMax = 0
    // Which heads the browser lists: skins first, so it isn't every SkyBlock head at once
    private var headFilter = 0
    private var trimScroll = 0
    private var selectedKey = 0
    private val armorModel = field("", 128) { v -> IC.edit(pieceUuid()) { armorModel = v.trim().takeIf { it.isNotEmpty() && Identifier.tryParse(it) != null } } }
    private val armorModelListener: (String) -> Unit = { v -> IC.edit(pieceUuid()) { armorModel = v.trim().takeIf { it.isNotEmpty() && Identifier.tryParse(it) != null } } }
    private val dyePicker = Picker({ currentColor() }) { c, _ -> pickColor(c) }

    // Item tab
    private var item: ItemStack = ItemStack.EMPTY
    private val modelListener: (String) -> Unit = { v -> IC.edit(IC.uuid(item)) { model = v.trim().takeIf { it.isNotEmpty() && Identifier.tryParse(it) != null } } }
    private val itemModel = field("", 128, modelListener)
    private val name = NameEditor { c -> IC.edit(IC.uuid(item)) { name = c?.let { IC.nameToJson(it) } } }
    private var selecting = false

    // Cape tab
    private fun editCape(block: CosmeticsSync.Cape.() -> Unit) { CosmeticsSync.cape()?.block() }
    private val capeTop = Picker({ CosmeticsSync.cape()?.top ?: 0xF2A65A }) { c, _ -> editCape { top = c } }
    private val capeBottom = Picker({ CosmeticsSync.cape()?.bottom ?: 0x5A6CF2 }) { c, _ -> editCape { bottom = c } }
    private val capeEmblem = Picker({ CosmeticsSync.cape()?.emblem ?: 0xFFFFFF }) { c, _ -> editCape { emblem = c } }

    init {
        piece = ARMOR.indices.firstOrNull { canEdit(armor(it)) } ?: 0
        selectPiece(piece)
        val p = player
        if (p != null) {
            val first = (listOf(p.mainHandItem) + ARMOR.map { p.getItemBySlot(it) } + (0 until 36).map { p.inventory.getItem(it) })
                .firstOrNull { IC.uuid(it).isNotEmpty() }
            if (first != null) selectItem(first)
        }
    }

    override fun panelSize() = 580 to 310

    override fun onDone() {
        IC.save()
        CosmeticsSync.save()
        minecraft.gui.setScreen(parent)
    }

    private fun cancel() {
        IC.restore(snapshot)
        IC.save()
        CosmeticsSync.setCape(capeSnapshot)
        CosmeticsSync.save()
        minecraft.gui.setScreen(parent)
    }

    // ---- pieces and items ----

    private fun armor(i: Int): ItemStack = player?.getItemBySlot(ARMOR[i]) ?: ItemStack.EMPTY
    private fun pieceStack() = armor(piece)
    private fun pieceUuid() = IC.uuid(pieceStack())

    private fun canEdit(s: ItemStack): Boolean {
        if (IC.uuid(s).isEmpty()) return false
        return s.`is`(Items.PLAYER_HEAD) || s.`is`(ItemTags.TRIMMABLE_ARMOR)
    }

    private fun selectPiece(i: Int) {
        piece = i
        selectedKey = 0
        trimScroll = 0
        setQuietly(armorModel, IC.get(pieceUuid())?.armorModel ?: "", armorModelListener)
    }

    fun selectItem(s: ItemStack) {
        item = s
        val c = IC.get(IC.uuid(s))
        setQuietly(itemModel, c?.model ?: "", modelListener)
        name.load(c?.name?.let { IC.nameFromJson(it) } ?: s.hoverName)
        name.focused = false
    }

    // ---- drawing ----

    override fun draw(ctx: GuiGraphicsExtractor) {
        header("Customize Your Gear", if (CosmeticsSync.enabled) "Change how your own gear looks. Others using KittyAddon see it too."
            else "Change how your own gear looks. Only you see it; Cosmetics Sync shares it.")
        // Tabs, at the header's right
        // Without item customization only the cape can be changed
        val labels = if (IC.enabled) listOf("Armor", "Item", "Cape") else listOf("", "", "Cape")
        val widths = labels.map { if (it.isEmpty()) -6 else tw(it, 8f).toInt() + 20 }
        var tx = px + pw - 14 - widths.sum() - 6
        for ((idx, label) in labels.withIndex()) {
            if (label.isEmpty()) continue
            val w = widths[idx]
            val on = tab == idx
            val hov = inside(tx, py + 12, w, 20)
            if (on) ScreenTheme.nRoundedRect(tx, py + 12, w, 20, 6, ACCENT)
            else ScreenTheme.nRoundedRectRing(tx, py + 12, w, 20, 6, 1, if (hov) ROW_HOVER else CARD_BG, if (hov) ACCENT else FIELD_BORDER)
            text(label, tx + 10f, py + 18f, 8f, if (on) DARK_TEXT else TEXT)
            hit(tx, py + 12, w, 20) { tab = idx; name.focused = false }
            tx += w + 6
        }

        val fy = footerLine()
        val hint = when (tab) { 0 -> "Click a worn piece below your player to change it"; 1 -> "Pick any item with a uuid"; else -> "Your cape shows on you, and on others' screens with Cosmetics Sync" }
        text(hint, px + 14f, fy + 13f, 7f, DIM)
        button("Done", px + pw - 14 - 72, fy + 6, 72, 20, primary = true) { onDone() }
        button("Cancel", px + pw - 14 - 72 - 8 - 72, fy + 6, 72, 20) { cancel() }

        val x = px + 14; val y = py + HEADER_H + 10
        val w = pw - 28; val h = fy - 8 - y
        when (tab) { 0 -> drawArmor(ctx, x, y, w, h); 1 -> drawItem(ctx, x, y, w, h); else -> drawCape(ctx, x, y, w, h) }
    }

    // ---- armor tab ----

    private fun drawArmor(ctx: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int) {
        val p = player ?: return
        // The player, with the worn pieces underneath
        val playerH = h - 26
        box(ctx, x, y, PLAYER_W, playerH)
        runCatching { InventoryScreen.extractEntityInInventoryFollowsMouse(ctx, x, y, x + PLAYER_W, y + playerH, playerH * 2 / 5, 0.0625f, mx.toFloat(), my.toFloat(), p) }
        val sy = y + playerH + 2
        box(ctx, x, sy, PLAYER_W, 24, SLOT_BG, 5)
        for (i in ARMOR.indices) {
            val s = armor(i)
            val cx = x + 2 + i * 20
            val ok = canEdit(s)
            if (i == piece && ok) ScreenTheme.roundedRect(ctx, cx, sy + 2, 20, 20, 4, ACCENT)
            if (i == piece && ok) ScreenTheme.roundedRect(ctx, cx + 1, sy + 3, 18, 18, 3, SLOT_BG)
            else if (ok && inside(cx, sy + 2, 20, 20)) ScreenTheme.roundedRect(ctx, cx, sy + 2, 20, 20, 4, 0xFF2A3140.toInt())
            if (!s.isEmpty) {
                ctx.item(s, cx + 2, sy + 4)
                if (!ok) ctx.item(BARRIER, cx + 2, sy + 4)
                if (inside(cx, sy + 2, 20, 20)) tip(s.getTooltipLines(Item.TooltipContext.of(minecraft.level!!), p, TooltipFlag.Default.NORMAL))
            }
            if (ok) hit(cx, sy + 2, 20, 20) { if (piece != i) selectPiece(i) }
        }

        val rx = x + PLAYER_W + PAD
        val rw = w - PLAYER_W - PAD
        val s = pieceStack()
        if (!canEdit(s)) {
            val msg = "Nothing customizable."
            text(msg, rx + (rw - tw(msg, 8f)) / 2f, y + h / 2f - 4, 8f, SUB)
            return
        }
        if (s.`is`(Items.PLAYER_HEAD)) { drawHeads(ctx, rx, y, rw, h); return }

        // Model override and trims share the top row, the dye is below
        val topH = 80
        val modelW = rw / 3
        box(ctx, rx, y, modelW, topH)
        val label = "Armor Model Override"
        text(label, rx + 5f, y + 6f, 7f, SUB)
        val fieldY = y + topH / 2 - 4
        val raw = armorModel.value.trim()
        drawField(armorModel, rx + 5, fieldY, modelW - 10, 18, "Asset id", raw.isNotEmpty() && Identifier.tryParse(raw) == null)
        if (inside(rx, y, modelW, topH) && !inside(rx + 5, fieldY, modelW - 10, 18))
            tip(listOf(Component.literal("Asset ID as seen in the equippable component."), Component.literal("'leather', 'diamond', etc, or a custom one.")))
        drawTrims(ctx, rx + modelW + 5, y, rw - modelW - 5, topH, s)
        drawColor(ctx, rx, y + topH + 5, rw, h - topH - 5, s)
    }

    private fun drawTrims(ctx: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, s: ItemStack) {
        box(ctx, x, y, w, h)
        val c = IC.get(IC.uuid(s))
        val patterns = listOf<Identifier?>(null) + IC.trimIds(false)
        val materials = IC.trimIds(true)
        val perRow = max(2, (w - 9) / CELL)
        val patRow = min((perRow + 1) / 2, 7)
        val matRow = min(perRow / 2, 6)
        val rows = max((patterns.size + patRow - 1) / patRow, (materials.size + matRow - 1) / matRow)
        val maxScroll = max(0, rows * CELL - (h - 6))
        trimScroll = trimScroll.coerceIn(0, maxScroll)
        val material = c?.trimMaterial ?: materials.firstOrNull()?.toString()
        pushClip(ctx, x + 3, y + 3, w - 6, h - 6)
        for ((i, pat) in patterns.withIndex()) {
            val bx = x + 3 + (i % patRow) * CELL
            val by = y + 3 + (i / patRow) * CELL - trimScroll
            val on = (pat?.toString() ?: "none") == (c?.trimPattern ?: "none")
            val icon = if (pat == null) BARRIER else s.copy().also { st ->
                st.remove(DataComponents.CUSTOM_DATA)
                // Without its uuid the copy loses its changes, so a piece turned into leather keeps that look here
                c?.model?.let { Identifier.tryParse(it) }?.let { m -> st.set(DataComponents.ITEM_MODEL, m) }
                c?.dye?.let { d -> st.set(DataComponents.DYED_COLOR, DyedItemColor(d)) }
                material?.let { IC.trim(it, pat.toString()) }?.let { t -> st.set(DataComponents.TRIM, t) }
            }
            cell(ctx, bx, by, on, icon, if (pat == null) "None" else title(pat.path) + " Armor Trim") {
                IC.edit(IC.uuid(s)) {
                    if (pat == null) { trimPattern = null; trimMaterial = null }
                    else { trimPattern = pat.toString(); trimMaterial = trimMaterial ?: material }
                }
            }
        }
        // Materials fill from the right, as in Skyblocker
        for ((i, mat) in materials.withIndex()) {
            val col = matRow - (i % matRow) - 1
            val bx = x + w - 3 - (matRow - col) * CELL
            val by = y + 3 + (i / matRow) * CELL - trimScroll
            val on = c?.trimMaterial == mat.toString()
            cell(ctx, bx, by, on, materialItem(mat), title(mat.path) + " Material") {
                IC.edit(IC.uuid(s)) { trimMaterial = mat.toString(); if (trimPattern == null) trimPattern = IC.trimIds(false).firstOrNull()?.toString() }
            }
        }
        popClip(ctx)
        if (inside(x, y, w, h)) scrollTarget = { d -> trimScroll = (trimScroll - d * 10).coerceIn(0, maxScroll) }
    }

    private fun materialItem(id: Identifier): ItemStack {
        for (name in listOf("${id.path}_ingot", id.path, "${id.path}_shard", "${id.path}_brick", "${id.path}_lazuli")) {
            val item = BuiltInRegistries.ITEM.getOptional(Identifier.withDefaultNamespace(name)).orElse(null)
            if (item != null && item != Items.AIR) return ItemStack(item)
        }
        return ItemStack(Items.BARRIER)
    }

    /** A 20x20 button showing an item, highlighted when picked. */
    private fun cell(ctx: GuiGraphicsExtractor, x: Int, y: Int, on: Boolean, icon: ItemStack, tooltip: String, action: () -> Unit) {
        val hov = inside(x, y, CELL, CELL)
        ScreenTheme.roundedRect(ctx, x + 1, y + 1, CELL - 2, CELL - 2, 3, when { on -> ACCENT; hov -> 0xFF3A4150.toInt(); else -> SLOT_BG })
        if (on) ScreenTheme.roundedRect(ctx, x + 2, y + 2, CELL - 4, CELL - 4, 2, SLOT_BG)
        ctx.item(icon, x + 2, y + 2)
        if (hov) tip(tooltip)
        hit(x, y, CELL, CELL, action = action)
    }

    private fun currentColor(): Int {
        val s = pieceStack()
        val c = IC.get(IC.uuid(s)) ?: return DyedItemColor.getOrDefault(s, DyedItemColor.LEATHER_COLOR) and 0xFFFFFF
        c.anim?.let { return it.keys.getOrNull(selectedKey)?.color ?: it.keys.first().color }
        return c.dye ?: (DyedItemColor.getOrDefault(s, DyedItemColor.LEATHER_COLOR) and 0xFFFFFF)
    }

    private fun pickColor(color: Int) {
        IC.edit(pieceUuid()) {
            val a = anim
            if (a == null) dye = color
            else anim = a.with(keys = a.keys.mapIndexed { i, k -> if (i == selectedKey) IC.Key(color, k.time) else k })
        }
    }

    private fun drawColor(ctx: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, s: ItemStack) {
        box(ctx, x, y, w, h)
        if (!IC.dyeable(s)) {
            // Only leather takes a dye, so the piece can become leather (worn and in the inventory) to be dyed
            val msg = "Only leather takes a dye. This piece can become leather to be dyed."
            text(msg, x + (w - tw(msg, 7.5f)) / 2f, y + h / 2f - 14, 7.5f, SUB)
            button("Turn Into Leather", x + w / 2 - 60, y + h / 2 + 2, 120, 18, primary = true) {
                IC.toLeather(s)
                setQuietly(armorModel, IC.get(pieceUuid())?.armorModel ?: "", armorModelListener)
            }
            return
        }
        val c = IC.get(IC.uuid(s))
        val anim = c?.anim
        val pad = 4
        val timelineH = if (anim != null) 18 else 0
        val sq = min(h - pad * 2 - 11 - timelineH, (w - pad * 2) / 3 / 2).coerceAtLeast(20)
        dyePicker.drawSquare(x + pad, y + pad, sq)
        val cx = x + pad + sq * 2 + 6
        val cw = x + w - pad - cx
        // Row 1: colour, Reset Color, Pick Dye
        dyePicker.drawHex(cx, y + pad, min(110, cw - 2 * 72 - 8))
        button("Pick Dye", x + w - pad - 70, y + pad, 70, 16) { minecraft.gui.setScreen(DyeSelectPopup(this) { picked -> applyDye(picked) }) }
        // A piece turned into leather goes all the way back; leather just loses its dye
        if (IC.isLeatherConversion(s)) button("Undo Leather", x + w - pad - 70 - 4 - 70, y + pad, 70, 16) {
            IC.undoLeather(s); selectedKey = 0
            setQuietly(armorModel, "", armorModelListener)
        }
        else button("Reset Color", x + w - pad - 70 - 4 - 70, y + pad, 70, 16) { IC.edit(IC.uuid(s)) { dye = null; this.anim = null }; selectedKey = 0 }
        // Rows 2 and 3: Animated with Delay, Cycle Back with Duration
        val r2 = y + pad + 24
        checkbox("Animated", anim != null, cx, r2) {
            IC.edit(IC.uuid(s)) {
                this.anim = if (this.anim == null) IC.Anim(listOf(IC.Key(0xFF0000, 0f), IC.Key(0x0000FF, 1f)), true, 0f, 1f) else null
            }
            selectedKey = 0
        }
        if (anim != null) {
            val sw = (w * 0.35f).toInt().coerceAtMost(cw - 90)
            slider("Delay: %.2fs".format(anim.delay), anim.delay, 0f, 2f, 0.02f, x + w - pad - sw, r2 - 4, sw) { v -> IC.edit(IC.uuid(s)) { this.anim = this.anim?.with(delay = v) } }
            checkbox("Cycle Back", anim.cycleBack, cx, r2 + 22) { IC.edit(IC.uuid(s)) { this.anim = this.anim?.with(cycleBack = !anim.cycleBack) } }
            slider("Duration: %.1fs".format(anim.duration), anim.duration, 0.1f, 10f, 0.1f, x + w - pad - sw, r2 + 18, sw) { v -> IC.edit(IC.uuid(s)) { this.anim = this.anim?.with(duration = v) } }
            drawTimeline(x + pad, y + h - pad - 15, w - pad * 2, s, anim)
        }
    }

    private fun applyDye(picked: DyeSelectPopup.Picked) {
        IC.edit(pieceUuid()) {
            when (picked) {
                is DyeSelectPopup.Picked.Solid -> { dye = picked.color; anim = null }
                is DyeSelectPopup.Picked.Animated -> { val (keys, back) = IC.keysFor(picked.colors); anim = IC.Anim(keys, back, 0f, 10f); dye = null }
            }
        }
        selectedKey = 0
    }

    /** The keyframe timeline: click it to add a keyframe, drag the middle ones, right click or Delete to remove one. */
    private fun drawTimeline(x: Int, y: Int, w: Int, s: ItemStack, anim: IC.Anim) {
        val keys = anim.keys
        if (selectedKey >= keys.size) selectedKey = 0
        val bh = 15
        val steps = 48
        for (i in 0 until steps) {
            val a = IC.colorAt(keys, i.toFloat() / steps) or 0xFF000000.toInt()
            val b = IC.colorAt(keys, (i + 1).toFloat() / steps) or 0xFF000000.toInt()
            UiRecorder.fillRectHGradient(x + w * i / steps.toFloat(), y.toFloat(), w / steps.toFloat() + 0.5f, bh.toFloat(), a, b)
        }
        UiRecorder.roundedRectRing(x.toFloat(), y.toFloat(), w.toFloat(), bh.toFloat(), 2f, 1f, 0, FIELD_BORDER)
        hit(x, y, w, bh) {
            val t = ((mx - x).toFloat() / w).coerceIn(0f, 1f)
            val list = keys.toMutableList().apply { add(IC.Key(IC.colorAt(keys, t), t)) }.sortedBy { it.time }
            IC.edit(IC.uuid(s)) { this.anim = this.anim?.with(keys = list) }
            selectedKey = list.indexOfFirst { it.time == t }
        }
        for ((i, k) in keys.withIndex()) {
            val kx = x + (k.time * w).toInt() - 3
            val sel = i == selectedKey
            UiRecorder.roundedRectRing(kx.toFloat(), y - 2f, 7f, bh + 4f, 2f, if (sel) 2f else 1f, k.color or 0xFF000000.toInt(), if (sel) -1 else 0xFF101318.toInt())
            val middle = i != 0 && i != keys.size - 1
            if (inside(kx - 1, y - 2, 9, bh + 4)) tip(listOf(Component.literal(hexOf(k.color)), Component.literal(if (middle) "Drag to move, right click to remove" else "Click to edit its colour")))
            hit(kx - 1, y - 2, 9, bh + 4) { selectedKey = i }
            if (middle) {
                hit(kx - 1, y - 2, 9, bh + 4, right = true) { removeKey(s, i) }
                drag(kx - 1, y - 2, 9, bh + 4) { dx, _ ->
                    selectedKey = i
                    val cur = IC.get(IC.uuid(s))?.anim ?: return@drag
                    val lo = cur.keys[i - 1].time + 0.01f; val hi = cur.keys[i + 1].time - 0.01f
                    val t = ((dx - x).toFloat() / w).coerceIn(lo, hi)
                    IC.edit(IC.uuid(s)) { this.anim = cur.with(keys = cur.keys.mapIndexed { j, kk -> if (j == i) IC.Key(kk.color, t) else kk }) }
                }
            }
        }
    }

    private fun removeKey(s: ItemStack, i: Int) {
        val cur = IC.get(IC.uuid(s))?.anim ?: return
        if (i == 0 || i == cur.keys.size - 1) return
        IC.edit(IC.uuid(s)) { anim = cur.with(keys = cur.keys.filterIndexed { j, _ -> j != i }) }
        selectedKey = (i - 1).coerceAtLeast(0)
    }

    private fun drawHeads(ctx: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int) {
        val uuid = pieceUuid()
        val c = IC.get(uuid)
        box(ctx, x, y, w, h)
        // Search, then which heads: skins (Hypixel's cosmetic skins), animated ones, helmets, or every head
        var cx = x + w - 4
        val filters = listOf("Skins", "Animated", "Helmets", "All")
        val chipW = filters.map { tw(it, 7f).toInt() + 12 }
        cx -= chipW.sum() + 4 * (filters.size - 1)
        drawField(headSearch, x + 4, y + 4, cx - 6 - (x + 4), 16, "Search heads...")
        for ((i, label) in filters.withIndex()) {
            chip(label, cx, y + 5, headFilter == i) { if (headFilter != i) { headFilter = i; headScroll = 0 } }
            cx += chipW[i] + 4
        }
        val q = headSearch.value.trim().lowercase()
        class Head(val name: String, val texture: String?, val animated: String?)
        val heads = ArrayList<Head>()
        heads += Head("None", null, null)
        if (headFilter == 1 || headFilter == 3) IC.animatedHeads.keys.sorted().forEach { heads += Head(title(it) + " (Animated)", null, it) }
        IC.skulls().filter { when (headFilter) { 0 -> it.category == "COSMETIC"; 2 -> it.category == "HELMET"; 1 -> false; else -> true } }
            .forEach { heads += Head(it.name, it.texture, null) }
        val shown = if (q.isEmpty()) heads else heads.filter { it.texture == null && it.animated == null || q in it.name.lowercase() }
        val gx = x + 4; val gy = y + 24
        val gw = w - 8; val gh = h - 28
        val cols = max(1, gw / CELL)
        headMax = max(0, ((shown.size + cols - 1) / cols) * CELL - gh)
        headScroll = headScroll.coerceIn(0, headMax)
        if (if (headFilter == 1) IC.animatedHeads.isEmpty() else IC.skulls().isEmpty())
            text("Loading heads...", gx.toFloat(), (gy + gh - 10).toFloat(), 7f, DIM)
        pushClip(ctx, gx, gy, gw, gh)
        val first = headScroll / CELL * cols
        val last = min(shown.size, first + (gh / CELL + 2) * cols)
        for (i in first until last) {
            val hd = shown[i]
            val bx = gx + (i % cols) * CELL
            val by = gy + (i / cols) * CELL - headScroll
            val on = when {
                hd.animated != null -> c?.animatedHead == hd.animated
                hd.texture != null -> c?.animatedHead == null && c?.head == hd.texture
                else -> c?.head == null && c?.animatedHead == null
            }
            val icon = when {
                hd.animated != null -> IC.headStack(IC.animatedFrame(hd.animated))
                hd.texture != null -> IC.headStack(IC.profile(hd.texture))
                else -> BARRIER
            }
            cell(ctx, bx, by, on, icon, hd.name) {
                IC.edit(uuid) { head = hd.texture; animatedHead = hd.animated }
            }
        }
        popClip(ctx)
        if (inside(gx, gy, gw, gh)) scrollTarget = { d -> headScroll = (headScroll - d * 20).coerceIn(0, headMax) }
    }

    // ---- cape tab ----

    private fun drawCape(ctx: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int) {
        val p = player ?: return
        box(ctx, x, y, PLAYER_W, h)
        drawBack(ctx, x, y, PLAYER_W, h)
        val rx = x + PLAYER_W + PAD
        val rw = w - PLAYER_W - PAD
        val cape = CosmeticsSync.cape()
        // On/off and the connection, then a box per colour
        val cw = checkbox("Wear a Cape", cape != null, rx, y + 5) { CosmeticsSync.setCape(if (cape == null) capeSnapshot?.copy() ?: CosmeticsSync.Cape() else null) }
        // Style: painted from your colours, a cycling rainbow or the kitty paw print
        if (cape != null) {
            var sx = rx + cw + 14
            for ((label, style) in listOf("Colors" to null, "Rainbow" to CosmeticsSync.RAINBOW, "Kitty Paws" to CosmeticsSync.KITTY))
                sx += chip(label, sx, y + 3, cape.style == style) { editCape { this.style = style } } + 4
        }
        val status = when {
            !CosmeticsSync.enabled -> "Cosmetics Sync is off: only you see it"
            CosmeticsSync.connected -> "Shared with ${CosmeticsSync.online()} other${if (CosmeticsSync.online() == 1) "" else "s"} online"
            else -> "Cosmetics Sync: connecting..."
        }
        text(status, rx + rw - tw(status, 7f), y + 6.5f, 7f, if (CosmeticsSync.connected) ACCENT else DIM)
        val by = y + 22
        val bh = h - 22
        val bw = (rw - 10) / 3
        val sq = min(60, (bw - 16) / 2)
        fun colorBox(i: Int, label: String, on: Boolean, flip: (() -> Unit)?, picker: Picker) {
            val bx = rx + i * (bw + 5)
            box(ctx, bx, by, bw, bh)
            if (flip == null) text(label, bx + 8f, by + 7.5f, 7f, SUB) else checkbox(label, on, bx + 8, by + 6, flip)
            if (cape == null || !on) return
            val used = picker.drawSquare(bx + 8, by + 24, sq)
            picker.drawHex(bx + 8, by + 24 + used + 4, sq * 2)
        }
        if (cape?.style == null) {
            colorBox(0, "Color", true, null, capeTop)
            colorBox(1, "Fade To", cape?.bottom != null, { editCape { bottom = if (bottom == null) 0x5A6CF2 else null } }, capeBottom)
        } else {
            // A rainbow or paw print cape brings its own colours
            box(ctx, rx, by, bw * 2 + 5, bh)
            val msg = if (cape.style == CosmeticsSync.RAINBOW) "The rainbow cycles through every colour." else "Pink, with paw prints."
            text(msg, rx + (bw * 2 + 5 - tw(msg, 7.5f)) / 2f, by + bh / 2f - 4, 7.5f, SUB)
        }
        colorBox(2, "Cat Emblem", cape?.emblem != null, { editCape { emblem = if (emblem == null) 0xFFFFFF else null } }, capeEmblem)
        if (cape == null) {
            val msg = "Turn on Wear a Cape to paint one."
            text(msg, rx + (rw - tw(msg, 8f)) / 2f, by + bh / 2f - 4, 8f, SUB)
        }
        if (inside(x, y, PLAYER_W, h) && p.isModelPartShown(net.minecraft.world.entity.player.PlayerModelPart.CAPE).not())
            tip("Your cape is turned off in Skin Customization.")
    }

    /** Your player from behind, swaying a little so the cape's sides show. */
    private fun drawBack(ctx: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int) {
        val p = player ?: return
        runCatching {
            val state = minecraft.entityRenderDispatcher.getRenderer(p).createRenderState(p, 1f)
            state.shadowPieces.clear()
            state.outlineColor = 0
            if (state is LivingEntityRenderState) {
                state.bodyRot = kotlin.math.sin(System.currentTimeMillis() / 1400.0).toFloat() * 35f
                state.yRot = 0f; state.xRot = 0f
                state.boundingBoxWidth /= state.scale; state.boundingBoxHeight /= state.scale; state.scale = 1f
            }
            val cam = Quaternionf().rotateX(Math.toRadians(8.0).toFloat())
            val rot = Quaternionf().rotateZ(Math.PI.toFloat()).mul(cam)
            ctx.entity(state, (h * 2 / 5).toFloat(), Vector3f(0f, state.boundingBoxHeight / 2f + 0.0625f, 0f), rot, cam, x, y, x + w, y + h)
        }
    }

    // ---- item tab ----

    private fun drawItem(ctx: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int) {
        if (item.isEmpty || IC.uuid(item).isEmpty()) {
            val msg = "Nothing customizable."
            text(msg, x + (w - tw(msg, 8f)) / 2f, y + h / 2f - 4, 8f, SUB)
            return
        }
        val uuid = IC.uuid(item)
        val c = IC.get(uuid)
        // The item, big, and Select Item
        val selW = 110; val topH = 80
        box(ctx, x, y, selW, topH)
        ctx.pose().pushMatrix()
        ctx.pose().translate((x + selW / 2 - 16).toFloat(), (y + 8).toFloat())
        ctx.pose().scale(2f, 2f)
        ctx.item(item, 0, 0)
        ctx.pose().popMatrix()
        if (inside(x + selW / 2 - 16, y + 8, 32, 32)) tip(item.getTooltipLines(Item.TooltipContext.of(minecraft.level!!), player, TooltipFlag.Default.NORMAL))
        button("Select Item", x + 8, y + topH - 26, selW - 16, 18) { minecraft.gui.setScreen(ItemSelectPopup(this) { selectItem(it) }) }

        // Glint, Select Model and the model override
        val ox = x + selW + 5; val ow = w - selW - 5
        box(ctx, ox, y, ow, topH)
        val bw = min(160, ow - 16)
        val glint = when (c?.glint) { null -> "Default"; true -> "ON"; false -> "OFF" }
        button("Glint: $glint", ox + 8, y + 8, bw, 18) {
            IC.edit(uuid) { this.glint = when (this.glint) { null -> true; true -> false; false -> null } }
        }
        button("Select Model", ox + 8, y + 30, bw, 18) {
            minecraft.gui.setScreen(ModelSelectPopup(this) { id -> itemModel.value = id.toString() })
        }
        val raw = itemModel.value.trim()
        drawField(itemModel, ox + 8, y + 52, bw, 18, "Item Model Override", raw.isNotEmpty() && Identifier.tryParse(raw) == null)
        text("The item's own look, or any item model id.", ox + bw + 16f, y + 57f, 6.5f, DIM)

        // The name editor
        val ny = y + topH + 6
        box(ctx, x, ny, w, h - topH - 6)
        text("NAME", x + 6f, ny + 5f, 7f, ACCENT)
        val fy = ny + 15
        val fw = w - 12
        ScreenTheme.roundedRect(ctx, x + 6, fy, fw, 20, 4, if (name.focused) ACCENT else FIELD_BORDER)
        ScreenTheme.roundedRect(ctx, x + 7, fy + 1, fw - 2, 18, 3, FIELD_BG)
        pushClip(ctx, x + 7, fy + 1, fw - 2, 18)
        name.draw(ctx, x + 7, fy + 1, fw - 2, 18)
        popClip(ctx)
        drag(x + 6, fy, fw, 20, { selecting = false }) { dx, _ ->
            name.focused = true
            if (!selecting) { name.click(dx, minecraft.hasShiftDown()); selecting = true } else name.dragTo(dx)
        }
        // Styles, Custom and Gradient
        var bx = x + 6
        val by = fy + 26
        for ((label, f) in FORMATS) {
            val on = name.has(f)
            val hov = inside(bx, by, 20, 18)
            if (on) ScreenTheme.nRoundedRect(bx, by, 20, 18, 4, ACCENT)
            else ScreenTheme.nRoundedRectRing(bx, by, 20, 18, 4, 1, if (hov) ROW_HOVER else FIELD_BG, if (hov) ACCENT else FIELD_BORDER)
            val lc = if (on) DARK_TEXT else TEXT
            if (f == ChatFormatting.BOLD) bold(label, bx + 10 - tw(label, 7.5f) / 2f - 0.5f, by + 5f, 7.5f, lc)
            else text(label, bx + 10 - tw(label, 7.5f) / 2f, by + 5f, 7.5f, lc)
            if (f == ChatFormatting.UNDERLINE) rect(bx + 7, by + 13, 7, 1, lc)
            if (f == ChatFormatting.STRIKETHROUGH) rect(bx + 7, by + 9, 7, 1, lc)
            hit(bx, by, 20, 18) { name.toggle(f); name.focused = true }
            bx += 22
        }
        bx += 6
        button("Custom", bx, by, 60, 18) { minecraft.gui.setScreen(ColorPopup(this, false) { a, _ -> name.color(a); name.focused = true }) }
        button("Gradient", bx + 64, by, 60, 18) { minecraft.gui.setScreen(ColorPopup(this, true) { a, b -> name.gradient(a, b); name.focused = true }) }
        // The 16 chat colours
        val cy = by + 24
        for ((i, rgb) in IC.CHAT_COLORS.withIndex()) {
            val sx = x + 6 + i * 20
            ScreenTheme.nRoundedRectRing(sx, cy, 18, 18, 4, 1, rgb or 0xFF000000.toInt(), if (inside(sx, cy, 18, 18)) ACCENT else FIELD_BORDER)
            if (inside(sx, cy, 18, 18)) tip(IC.CHAT_COLOR_NAMES[i])
            hit(sx, cy, 18, 18) { name.color(rgb); name.focused = true }
        }
        text("Leave the name field empty to remove the custom name. Select text to style just that part.", x + 6f, cy + 24f, 6.5f, DIM)
    }

    // ---- input ----

    private var scrollTarget: ((Int) -> Unit)? = null

    override fun extractRenderState(ctx: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        scrollTarget = null
        super.extractRenderState(ctx, mouseX, mouseY, delta)
    }

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        name.focused = false
        return super.mouseClicked(click, doubled)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        scrollTarget?.invoke(verticalAmount.toInt().let { if (it == 0) (if (verticalAmount > 0) 1 else -1) else it })
        return true
    }

    override fun keyPressed(input: KeyEvent): Boolean {
        if (tab == 0 && focused == null && input.key() == InputConstants.KEY_DELETE) {
            val s = pieceStack()
            if (IC.get(IC.uuid(s))?.anim != null) { removeKey(s, selectedKey); return true }
        }
        if (name.focused && tab == 1) {
            if (input.key() == InputConstants.KEY_ESCAPE || input.key() == InputConstants.KEY_RETURN) { name.focused = false; return true }
            if (name.keyPressed(input)) return true
            return true
        }
        return super.keyPressed(input)
    }

    override fun charTyped(input: CharacterEvent): Boolean {
        if (name.focused && tab == 1) return name.charTyped(input) || true
        return super.charTyped(input)
    }
}
