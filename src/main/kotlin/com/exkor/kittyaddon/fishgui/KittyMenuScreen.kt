// Adapted from FishMod (github.com/Redfish247/FishModDungeons, CC0 1.0): the /fm settings menu, fed with KittyAddon's modules
package com.exkor.kittyaddon.fishgui

import com.exkor.kittyaddon.config.KittyConfig
import com.exkor.kittyaddon.gui.Module
import com.exkor.kittyaddon.gui.Modules

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.util.Mth
import kotlin.reflect.KMutableProperty0

private val FORMAT_CODE_RE = Regex("[&§][0-9a-fk-orxA-FK-ORX]")

private val HEX_CODE_RE = Regex("&#[0-9a-fA-F]{6}")

class KittyMenuScreen : Screen(Component.literal("KittyAddon")), HasUiOverlay {

    private val columns: MutableList<Column> = ArrayList()
    private var searchText = ""

    private var visibleCacheSearch: String? = null
    private val visibleFeaturesCache = HashMap<Column, List<Feature>>()
    private var searchFocused = false
    private var activeSlider: Setting? = null
    private var activeSliderX = 0
    private var activeSliderW = SLIDER_W
    private var activeInput: Setting? = null
    private var capturingKeybind: KeybindSetting? = null
    private var searchField: EditBox? = null
    private var resetArmed = false
    private var resetArmedAt = 0L
    private var hoverDesc: String? = null
    private var hoverDescX = 0
    private var hoverDescY = 0
    private var hScroll = 0
    private var hScrollAnim = 0.0
    private var dragColumn: Column? = null
    private var dragGrabDX = 0
    private var dragMouseX = 0
    private var dragColumnMerge = false

    private var dragTabParent: Column? = null
    private var dragTabChild: Column? = null
    private var dragTabGrabDY = 0
    private var dragTabMouseX = 0
    private var dragTabMouseY = 0
    private var dragTabRightClick = false

    private var pressX = 0
    private var pressY = 0
    private var dragMoved = false
    private val foldedColumns = HashSet<String>()
    private var stackScroll = 0
    private var stackDragCol: Column? = null
    private var stackDragY = 0
    private var stackGrabDY = 0
    // eased per-tab stack Y, keyed by column name
    private val stackAnimY = HashMap<String, Double>()
    // unfold drop start time per column name
    private val unfoldStart = HashMap<String, Long>()
    // stack groups showing their children, keyed by host name
    private val expandedGroups = HashSet<String>()

    private val screenOpenTime = System.currentTimeMillis()
    private var closing = false
    private var closeStartTime = 0L
    private var closeFinalized = false

    init {
        try { buildCategories() } catch (t: Throwable) { FishDiag.fail("KittyMenuScreen.2", "buildCategories failed after ${columns.size} columns", t) }
        try { applySavedColumnOrder() } catch (t: Throwable) { FishDiag.fail("KittyMenuScreen.3", "applySavedColumnOrder failed for '${FishSettings.fmColumnOrder}'", t) }
        loadFoldedColumns()
    }


    private fun buildCategories() {
        for (category in Module.Category.entries) {
            val modules = Modules.ALL.filter { it.category() == category }
            if (modules.isEmpty()) continue
            val column = Column(category.title)
            for (module in modules) {
                val f = if (module.isToggleable) Feature(module.name(), { module.isEnabled }, { module.setEnabled().accept(it) })
                        else Feature(module.name(), null, null)
                for (s in module.settings()) f.sub.add(adapt(s))
                column.features.add(f)
            }
            columns.add(column)
        }
        columns.addAll(com.exkor.kittyaddon.fm.Features.columns())
        run {
            val f = Feature("UI Customization", null, null)
            f.sub.add(SubcategoryHeader("Background"))
            f.sub.add(DropdownSetting("Background Preset", "", arrayOf("Dark Glass", "Deep Blue", "Crimson", "Violet", "Custom"),
                { FishSettings.fmBgPreset },
                { v -> FishSettings.fmBgPreset = v }))
            f.sub.add(ColorPickerSetting("Custom Color", "", FishSettings::fmBgCustomColor).gatedBy { FishSettings.fmBgPreset == "Custom" })
            f.sub.add(SliderIntSetting("Background Alpha %", "0% invisible - 100% solid", FishSettings::fmBgAlpha, 0, 100))
            f.sub.add(SubcategoryHeader("Accent"))
            f.sub.add(ColorPickerSetting("Accent Color", "", FishSettings::fmButtonColor))
            f.sub.add(SliderIntSetting("Accent Opacity %", "0% invisible - 100% solid", FishSettings::fmButtonAlpha, 0, 100))
            f.sub.add(SubcategoryHeader("Buttons"))
            f.sub.add(SliderIntSetting("Button Opacity %", "Feature row fill, separate from the background", FishSettings::fmRowBgAlpha, 0, 100))
            f.sub.add(ColorPickerSetting("Enabled Tint Color", "Tint on an enabled row", FishSettings::fmRowColor))
            f.sub.add(SliderIntSetting("Enabled Tint %", "0% invisible - 100% solid", FishSettings::fmRowAlpha, 0, 100))
            f.sub.add(SubcategoryHeader("Cascade Animation"))
            f.sub.add(ToggleSetting("Menu Animations", "Off = the menu just appears; no cascade / expand / toggle slides", FishSettings::fmAnimations))
            f.sub.add(SliderIntSetting("Drop Duration (ms)", "200 snappy - 1200 dramatic", FishSettings::fmDropDurationMs, 200, 1200, 25).gatedBy { FishSettings.fmAnimations })
            f.sub.add(SliderIntSetting("Stagger Delay (ms)", "Extra delay per column, 0 = all at once", FishSettings::fmStaggerDelayMs, 0, 120, 5).gatedBy { FishSettings.fmAnimations })
            f.sub.add(DropdownSetting("Exit Style", "How columns animate on close", arrayOf("Floor Fall", "Reverse Curtain"),
                { FishSettings.fmExitStyle },
                { v -> FishSettings.fmExitStyle = v }).gatedBy { FishSettings.fmAnimations })
            f.sub.add(SubcategoryHeader("Size"))
            f.sub.add(SliderIntSetting("Menu Scale %", "100% = default size", FishSettings::guiScaleMain, 50, 150, 5))
            columns.firstOrNull { it.name == Module.Category.CLIENT.title }?.features?.add(0, f)
        }
    }

    /** KittyAddon's setting types as menu settings. */
    private fun adapt(s: com.exkor.kittyaddon.gui.Setting): Setting = when (s) {
        is com.exkor.kittyaddon.gui.Setting.Bool -> ToggleSetting(s.name(), s.description(), { s.getter().get() }, { s.setter().accept(it) })
        is com.exkor.kittyaddon.gui.Setting.ColorPick -> ColorPickerSetting(s.name(), s.description(),
            { 0xFF000000.toInt() or s.getter().asInt }, { s.setter().accept(it and 0xFFFFFF) })
        is com.exkor.kittyaddon.gui.Setting.Choice<*> -> choice(s)
        is com.exkor.kittyaddon.gui.Setting.Number -> if (s.step() >= 1.0 && s.min() == Math.rint(s.min()))
            SliderIntSetting(s.name(), s.description(), { s.getter().asDouble.toInt() }, { s.setter().accept(it.toDouble()) },
                s.min().toInt(), s.max().toInt(), s.step().toInt())
        else SliderDoubleSetting(s.name(), s.description(), { s.getter().asDouble },
            { s.setter().accept(Math.clamp(Math.round(it / s.step()) * s.step(), s.min(), s.max())) }, s.min(), s.max())
    }

    private fun <T> choice(s: com.exkor.kittyaddon.gui.Setting.Choice<T>): Setting {
        val labels = s.values().map { s.label().apply(it) }.toTypedArray()
        return DropdownSetting(s.name(), s.description(), labels, { s.valueLabel() },
            { v -> s.setter().accept(s.values()[Math.max(labels.indexOf(v), 0)]) })
    }

    private fun applySavedColumnOrder() {
        val saved = FishSettings.fmColumnOrder
        if (saved.isBlank()) return
        val byName = columns.associateBy { it.name }
        val used = HashSet<String>()
        data class Slot(val names: List<String>, val activeIdx: Int)
        val slots = ArrayList<Slot>()
        for (slot in saved.split(",")) {
            if (slot.isBlank()) continue
            val colon = slot.indexOf(':')
            val (names, activeIdx) = if (colon > 0 && slot.substring(0, colon).all { it.isDigit() })
                slot.substring(colon + 1).split("+") to (FishDiag.notNull(slot.substring(0, colon).toIntOrNull(), "KittyMenuScreen.6") { "saved column slot index not an int: '$slot'" } ?: 0)
            else
                listOf(slot) to 0
            val known = names.filter { byName[it] != null && used.add(it) }
            if (known.isNotEmpty()) slots.add(Slot(known, activeIdx))
        }
        for (c in columns) if (used.add(c.name)) slots.add(Slot(listOf(c.name), 0))

        val reordered = ArrayList<Column>(columns.size)
        for (slot in slots) {
            val members = slot.names.map { byName.getValue(it) }
            val host = members[0]
            host.children.clear()
            if (members.size > 1) {
                host.children.addAll(members)
                host.activeChild = slot.activeIdx.coerceIn(0, members.size - 1)
            }
            reordered.add(host)
        }
        columns.clear()
        columns.addAll(reordered)
    }

    private fun saveColumnOrder() {
        FishSettings.fmColumnOrder = columns.joinToString(",") { top ->
            if (top.isGroup()) top.activeChild.toString() + ":" + top.children.joinToString("+") { it.name }
            else top.name
        }
    }

    private fun loadFoldedColumns() {
        foldedColumns.clear()
        for (n in FishSettings.fmFoldedColumns.split(",")) if (n.isNotBlank()) foldedColumns.add(n)
    }

    private fun saveFoldedColumns() {
        FishSettings.fmFoldedColumns = foldedColumns.joinToString(",")
    }

    private fun isFolded(c: Column): Boolean = c.name in foldedColumns

    private fun toggleFold(c: Column) {
        val unfolding = isFolded(c)
        if (unfolding) foldedColumns.remove(c.name) else foldedColumns.add(c.name)
        saveFoldedColumns()
        frameVisibleColumns = null
        if (unfolding) {
            if (FishSettings.fmAnimations) unfoldStart[c.name] = System.currentTimeMillis() else unfoldStart.remove(c.name)
            val idx = visibleColumns().indexOf(c)
            if (idx >= 0) hScroll = idx * (columnWidth() + COLUMN_GUTTER)
        }
        hScroll = Mth.clamp(hScroll, 0, maxHScroll())
    }

    private fun left(): Int = 0
    private fun top(): Int = 0
    private fun right(): Int = (this.width / UiScale.factor()).toInt()
    private fun bottom(): Int = (this.height / UiScale.factor()).toInt()

    private fun vx(real: Number): Int = (real.toDouble() / UiScale.factor()).toInt()

    private fun cx0(): Int = left() + MARGIN + STACK_W + COLUMN_GUTTER
    private fun cx1(): Int = right() - MARGIN
    private fun cyTop(): Int = top() + TOP_BAR_H + MARGIN + HEADER_H
    private fun cyBot(): Int = bottom() - BOTTOM_RESERVE

    private fun refreshVisibleCacheIfStale() {
        val f = searchText.lowercase()
        if (f == visibleCacheSearch) return
        visibleCacheSearch = f
        visibleFeaturesCache.clear()
    }

    private fun visibleFeatures(c: Column): List<Feature> {
        refreshVisibleCacheIfStale()
        return visibleFeaturesCache.getOrPut(c) {
            val f = visibleCacheSearch!!
            val out = ArrayList<Feature>()
            for (ft in c.features) {
                if (f.isEmpty() || ft.name.lowercase().contains(f)) out.add(ft)
            }
            out
        }
    }

    private fun visibleColumns(): List<Column> {
        if (frameCaching) frameVisibleColumns?.let { return it }
        return computeVisibleColumns().also { if (frameCaching) frameVisibleColumns = it }
    }

    private fun computeVisibleColumns(): List<Column> {
        refreshVisibleCacheIfStale()
        val out = ArrayList<Column>()
        for (c in columns) {
            val matches = if (c.isGroup()) c.children.any { visibleFeatures(it).isNotEmpty() } else visibleFeatures(c).isNotEmpty()
            if (visibleCacheSearch!!.isEmpty()) { if (!isFolded(c)) out.add(c) }
            else if (matches) out.add(c)
        }
        return out
    }

    private fun fmDropMs(): Int = if (FishSettings.fmAnimations) FishSettings.fmDropDurationMs else 0
    private fun fmStagMs(): Int = if (FishSettings.fmAnimations) FishSettings.fmStaggerDelayMs else 0

    private fun exitTotalDurationMs(): Long {
        val n = visibleColumns().size
        return fmDropMs().toLong() + fmStagMs().toLong() * Math.max(0, n - 1)
    }

    private fun requestClose() {
        if (closing) return
        closing = true
        closeStartTime = System.currentTimeMillis()
    }

    private fun openEase(index: Int): Float {
        if (!FishSettings.fmAnimations) return 1f
        val delay = index.toLong() * fmStagMs()
        val elapsed = System.currentTimeMillis() - screenOpenTime - delay
        if (elapsed <= 0L) return 0f
        val dur = fmDropMs().toFloat()
        val t = if (dur <= 0f) 1f else Mth.clamp(elapsed / dur, 0f, 1f)
        return Easing.easeOutBack(t)
    }

    private fun closeEase(index: Int): Float {
        if (!FishSettings.fmAnimations) return 1f
        val n = visibleColumns().size
        val order = n - 1 - index
        val delay = order.toLong() * fmStagMs()
        val elapsed = System.currentTimeMillis() - closeStartTime - delay
        if (elapsed <= 0L) return 0f
        val dur = fmDropMs().toFloat()
        val t = if (dur <= 0f) 1f else Mth.clamp(elapsed / dur, 0f, 1f)
        return Easing.easeInOutCubic(t)
    }

    private fun isColumnOpening(index: Int): Boolean {
        if (!FishSettings.fmAnimations) return false
        val delay = index.toLong() * fmStagMs()
        val elapsed = System.currentTimeMillis() - screenOpenTime - delay
        return elapsed < fmDropMs()
    }

    private fun isColumnClosing(index: Int): Boolean {
        if (!closing || !FishSettings.fmAnimations) return false
        val n = visibleColumns().size
        val order = n - 1 - index
        val delay = order.toLong() * fmStagMs()
        val elapsed = System.currentTimeMillis() - closeStartTime - delay
        return elapsed < fmDropMs()
    }

    private fun anyColumnAnimating(): Boolean {
        val n = visibleColumns().size
        for (i in 0 until n) {
            if (isColumnOpening(i) || isColumnClosing(i)) return true
        }
        return false
    }

    private fun columnYOffset(index: Int, restTop: Int): Float {
        if (closing) {
            val ease = closeEase(index)
            if (ease <= 0f) return 0f
            val dist = (bottom() - top()).toFloat()
            return if (FishSettings.fmExitStyle == "Reverse Curtain") -dist * ease else dist * ease
        }
        val ease = openEase(index)
        return -restTop.toFloat() * (1f - ease)
    }

    private fun unfoldYOffset(c: Column, restTop: Int): Float {
        val st = unfoldStart[c.name] ?: return 0f
        val dur = fmDropMs().toFloat()
        val elapsed = System.currentTimeMillis() - st
        if (dur <= 0f || elapsed >= dur || closing) { unfoldStart.remove(c.name); return 0f }
        val ease = Easing.easeOutBack(Mth.clamp(elapsed / dur, 0f, 1f))
        return -(restTop + (bottom() - restTop) * 0.25f) * (1f - ease)
    }

    private fun currentCardBg(): Int {
        val alpha = Mth.clamp(Math.round(FishSettings.fmBgAlpha * 2.55f), 0, 255)
        return (alpha shl 24) or cardBgRgb()
    }

    private fun cardBgRgb(): Int {
        return when (FishSettings.fmBgPreset) {
            "Deep Blue" -> 0x0F1E3D
            "Crimson" -> 0x3D0F14
            "Violet" -> 0x2A0F3D
            "Custom" -> FishSettings.fmBgCustomColor and 0xFFFFFF
            else -> 0x14181D
        }
    }

    private fun brighten(rgb: Int, amount: Int): Int {
        val a = (rgb ushr 24) and 0xFF
        val r = Mth.clamp(((rgb ushr 16) and 0xFF) + amount, 0, 255)
        val g = Mth.clamp(((rgb ushr 8) and 0xFF) + amount, 0, 255)
        val b = Mth.clamp((rgb and 0xFF) + amount, 0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun refreshButtonTheme() {
        val rgb = FishSettings.fmButtonColor and 0xFFFFFF
        val alpha = Mth.clamp(Math.round(FishSettings.fmButtonAlpha * 2.55f), 0, 255)
        ACCENT = (alpha shl 24) or rgb
        ACCENT_HOVER = brighten(ACCENT, 28)

        val btnAlpha = Mth.clamp(Math.round(FishSettings.fmRowBgAlpha * 2.55f), 0, 255)
        ROW_BUTTON = (btnAlpha shl 24) or (brighten(cardBgRgb(), 10) and 0xFFFFFF)

        val rowRgb = FishSettings.fmRowColor and 0xFFFFFF
        val rowAlpha = Mth.clamp(Math.round(FishSettings.fmRowAlpha * FishSettings.fmRowBgAlpha * 0.0255f), 0, 255)
        ROW_ENABLED = (rowAlpha shl 24) or rowRgb
    }

    private fun columnWidth(): Int {
        val n = visibleColumns().size
        if (n == 0) return 0
        val avail = (cx1() - cx0()) - (n - 1) * COLUMN_GUTTER
        return (avail / n).coerceIn(MIN_COLUMN_W, MAX_COLUMN_W)
    }

    private fun columnX0(visibleIndex: Int): Int {
        return cx0() + visibleIndex * (columnWidth() + COLUMN_GUTTER) - Math.round(hScrollAnim).toInt()
    }

    private fun totalColumnsWidth(): Int {
        val n = visibleColumns().size
        if (n == 0) return 0
        return n * columnWidth() + (n - 1) * COLUMN_GUTTER
    }

    private fun maxHScroll(): Int = Math.max(0, totalColumnsWidth() - (cx1() - cx0()))

    private fun clampHScroll() {
        hScroll = Mth.clamp(hScroll, 0, maxHScroll())
        hScrollAnim += (hScroll - hScrollAnim) * 0.35
        if (Math.abs(hScroll - hScrollAnim) < 0.5) hScrollAnim = hScroll.toDouble()
    }

    private class RowLayout(
        val feature: Feature,
        val rowTop: Int, val rowBottom: Int,
        val subTop: Int, val subBottom: Int
    )

    private fun layoutColumn(c: Column, scrollOffset: Int, topY: Int = cyTop()): List<RowLayout> {
        if (!frameCaching) return computeLayout(c, scrollOffset, topY)
        return frameLayouts.getOrPut(Triple(c, scrollOffset, topY)) { computeLayout(c, scrollOffset, topY) }
    }

    private fun computeLayout(c: Column, scrollOffset: Int, topY: Int): List<RowLayout> {
        val out = ArrayList<RowLayout>()
        var y = topY - scrollOffset
        for (f in visibleFeatures(c)) {
            val rowTop = y
            val rowBottom = y + ROW_H
            y = rowBottom
            val subH = f.animatedSubHeight()
            val subTop = y
            val subBottom = y + subH
            if (subH > 0) y = subBottom
            y += ROW_GAP
            out.add(RowLayout(f, rowTop, rowBottom, subTop, subBottom))
        }
        return out
    }

    private fun columnContentHeight(c: Column): Int {
        val rows = layoutColumn(c, 0)
        if (rows.isEmpty()) return 6
        val last = rows[rows.size - 1]
        return Math.max(last.rowBottom, last.subBottom) - cyTop() + ROW_GAP + 6
    }
    private fun maxScrollFor(c: Column, viewportH: Int): Int = Math.max(0, columnContentHeight(c) - viewportH)
    private fun clampScroll(c: Column, viewportH: Int) { c.scroll = Mth.clamp(c.scroll, 0, maxScrollFor(c, viewportH)) }

    private fun clampAllScrolls() {
        val full = cyBot() - cyTop()
        for (c in visibleColumns()) {
            if (c.isGroup()) {
                for (seg in stackSegments(c, cyTop() - HEADER_H, cyBot())) clampScroll(seg.col, seg.segBot - seg.bodyTop)
            } else {
                clampScroll(c, full)
            }
        }
    }

    private class StackSegment(val col: Column, val segTop: Int, val segBot: Int) {
        val bodyTop: Int get() = segTop + HEADER_H
    }

    private fun stackSegments(c: Column, top: Int, bot: Int): List<StackSegment> {
        val n = c.children.size
        if (n == 0) return emptyList()
        val out = ArrayList<StackSegment>(n)
        var y = top
        for (i in 0 until n) {
            val child = c.children[i]
            val segTop = y
            val segBot = if (i == n - 1) bot else Math.min(bot, segTop + HEADER_H + columnContentHeight(child))
            out.add(StackSegment(child, segTop, segBot))
            y = segBot + COLUMN_GUTTER
        }
        return out
    }

    override fun extractBackground(ctx: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) { }
    override fun extractTransparentBackground(ctx: GuiGraphicsExtractor) { }

    private var widgetRenderFailureLogged = false
    private var recorderSizeLogged = false

    private var frameCaching = false
    private var frameVisibleColumns: List<Column>? = null
    private val frameLayouts = HashMap<Triple<Column, Int, Int>, List<RowLayout>>()

    override fun extractRenderState(ctx: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        frameVisibleColumns = null
        frameLayouts.clear()
        frameCaching = true
        try {
            extractRenderStateCached(ctx, mouseX, mouseY, delta)
        } catch (t: Throwable) {
            FishDiag.fail("KittyMenuScreen.7", "KittyMenuScreen render failed closing=$closing columns=${columns.size}", t)
        } finally {
            frameCaching = false
        }
    }

    private fun extractRenderStateCached(ctx: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        refreshButtonTheme()
        if (resetArmed && System.currentTimeMillis() - resetArmedAt > 3000) resetArmed = false
        clampAllScrolls()
        clampHScroll()

        if (closing && !closeFinalized && System.currentTimeMillis() - closeStartTime >= exitTotalDurationMs()) {
            closeFinalized = true
            KittyConfig.save()
            super.onClose()
            return
        }

        UiRecorder.clear()

        extractBlurredBackground(ctx)
        ctx.fillGradient(0, 0, this.width, this.height, DIM_TOP, DIM_BOT)

        val vmx = vx(mouseX)
        val vmy = vx(mouseY)

        hoverDesc = null
        try {
            renderTopBar(ctx, vmx, vmy)
            renderContent(ctx, vmx, vmy)
            renderSearchBar(ctx, vmx, vmy)
            renderHint(ctx)
            renderHoverTooltip(ctx)
        } catch (t: Throwable) {
            FishDiag.fail("KittyMenuScreen.10", "widget rendering failed search='$searchText' hScroll=$hScroll", t)
            if (!widgetRenderFailureLogged) {
                widgetRenderFailureLogged = true
                FishDiag.LOGGER.error("[KittyMenuScreen] widget rendering failed - screen will show blur only", t)
            }
        }

        if (!recorderSizeLogged) {
            recorderSizeLogged = true
            FishDiag.LOGGER.debug("[UiRenderer] extractRenderState queued {} draw commands", UiRecorder.size())
        }

        super.extractRenderState(ctx, mouseX, mouseY, delta)
    }

    private fun topBarButtonRects(): Array<IntArray> {
        val labels = arrayOf("Panels", "Edit HUD", if (resetArmed) "Confirm?" else "Reset", "Save & Close")
        val bh = 20
        val gap = 8
        val y = MARGIN - 2
        val rects = Array(4) { IntArray(0) }
        var x = right() - MARGIN
        for (i in 3 downTo 0) {
            val w = sw(this.font, labels[i], 0.85f) + 20
            x -= w
            rects[i] = intArrayOf(x, y, w, bh)
            x -= gap
        }
        return rects
    }

    private fun renderTopBar(ctx: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val ws = 1.3f
        sst(ctx, this.font, "Kitty", MARGIN, MARGIN, TEXT_COLOR, ws)
        val fw = sw(this.font, "Kitty", ws)
        sst(ctx, this.font, "Addon", MARGIN + fw, MARGIN, ACCENT, ws)

        val labels = arrayOf("Panels", "Edit HUD", if (resetArmed) "Confirm?" else "Reset", "Save & Close")
        val filled = booleanArrayOf(false, false, false, true)
        val accents = intArrayOf(ACCENT, ACCENT, if (resetArmed) 0xFFE05A5A.toInt() else ACCENT, ACCENT)
        val rects = topBarButtonRects()
        for (i in 0 until 4) {
            val r = rects[i]
            val hover = mouseX >= r[0] && mouseX <= r[0] + r[2] && mouseY >= r[1] && mouseY <= r[1] + r[3]
            drawPillButton(ctx, r[0], r[1], r[2], r[3], labels[i], filled[i], accents[i], hover)
        }
    }

    private fun drawPillButton(ctx: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, label: String, filled: Boolean, accent: Int, hover: Boolean) {
        val textW = sw(this.font, label, 0.85f)
        if (filled) {
            roundedRect(ctx, x, y, w, h, h / 2, if (hover) ACCENT_HOVER else accent)
            sst(ctx, this.font, label, x + (w - textW) / 2, y + (h - 8) / 2, 0xFFFFFFFF.toInt(), 0.85f)
        } else {
            roundedRectRing(ctx, x, y, w, h, h / 2 - 1, 1, if (hover) 0xFF20272E.toInt() else 0xFF171C21.toInt(), if (hover) ACCENT_HOVER else accent)
            sst(ctx, this.font, label, x + (w - textW) / 2, y + (h - 8) / 2, if (hover) ACCENT_HOVER else TEXT_COLOR, 0.85f)
        }
    }

    private fun renderSearchBar(ctx: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val bw = 190
        val bh = 24
        val bx = (right() - bw) / 2
        val by = bottom() - BOTTOM_RESERVE + (BOTTOM_RESERVE - bh) / 2 - 8
        roundedRectRing(ctx, bx, by, bw, bh, bh / 2, 1, 0xFF14181D.toInt(), if (searchFocused) ACCENT else 0xFF3A3F48.toInt())

        val gx = bx + 16
        val gy = by + bh / 2 - 1
        disc(ctx, gx, gy, 3, SUBTEXT_COLOR)
        UiRecorder.fillRect((gx + 2).toFloat(), (gy + 2).toFloat(), 4f, 1f, SUBTEXT_COLOR)

        var field = searchField
        if (field == null) {
            field = EditBox(this.font, bx + 30, by + 6, bw - 40, bh - 12, Component.empty())
            field.setMaxLength(48)
            field.setBordered(false)
            field.setResponder { s -> searchText = s; for (c in columns) c.scroll = 0 }
            searchField = field
        } else {
            field.setX(bx + 30); field.setY(by + 6); field.setWidth(bw - 40)
        }
        if (searchText.isEmpty() && !searchFocused) {
            sst(ctx, this.font, "Search…", bx + 30, by + (bh - 8) / 2, SUBTEXT_COLOR, 0.9f)
        } else {
            nvgTextFieldContent(field, bx + 30, by + 6, bw - 40, bh - 12)
        }
    }

    private fun renderHint(ctx: GuiGraphicsExtractor) {
        // Keycap controls box, same style as the HUD editor's
        val rows = arrayOf("Click" to "Fold a column", "Drag" to "Move a column", "Right-drag" to "Merge onto another", "Right-click" to "Show merged tabs")
        val ts = 10f
        val ks = 9.5f
        val rowH = 14.5f
        val capH = rowH - 2f
        val pad = 5f
        val capCol = rows.maxOf { UiRecorder.textWidth(it.first, ks) } + 6f
        val cw = pad * 2 + capCol + 5f + rows.maxOf { UiRecorder.textWidth(it.second, ts) }
        val ch = pad * 2 + rows.size * rowH - 2f
        val bx = (left() + MARGIN).toFloat()
        val by = bottom() - ch - 3f
        UiRecorder.roundedRectRing(bx, by, cw, ch, 5f, 1f, 0xE00E1115.toInt(), 0xFF2B333C.toInt())
        var y = by + pad
        for ((k, t) in rows) {
            UiRecorder.roundedRectRing(bx + pad, y, UiRecorder.textWidth(k, ks) + 6f, capH, 2f, 1f, 0xFF1B2027.toInt(), 0xFF3A3F48.toInt())
            UiRecorder.text(k, bx + pad + 3f, y + (capH - ks) / 2f, ks, TEXT_COLOR)
            UiRecorder.text(t, bx + pad + capCol + 5f, y + (capH - ts) / 2f, ts, 0xFFAEB8C2.toInt())
            y += rowH
        }
    }

    private fun renderColumnCard(ctx: GuiGraphicsExtractor, c: Column, x0: Int, x1: Int, headerTop: Int, cardBottom: Int, mouseX: Int, mouseY: Int, showPopOut: Boolean = false) {
        val hy = headerTop
        val w = x1 - x0
        UiRecorder.dropShadow(x0.toFloat(), hy.toFloat(), w.toFloat(), (cardBottom - hy).toFloat(), CARD_RADIUS.toFloat(), 10f, 0x60000000)
        roundedRect(ctx, x0, hy, w, cardBottom - hy, CARD_RADIUS, currentCardBg())
        UiRecorder.fillRectTopRounded(x0.toFloat(), hy.toFloat(), w.toFloat(), HEADER_STRIP_H.toFloat(), CARD_RADIUS.toFloat(), ACCENT)
        val titleClip = w - (if (showPopOut) 40 else 20)
        sst(ctx, this.font, ellipsize(c.name, titleClip), x0 + 10, hy + HEADER_STRIP_H + 6, TEXT_COLOR, 1f)
        c.sub()?.let { sst(ctx, this.font, ellipsize(it, titleClip, 0.8f), x0 + 10, hy + HEADER_STRIP_H + 19, SUBTEXT_COLOR, 0.8f) }
        if (showPopOut) {
            val r = popOutIconRect(x1, hy)
            val hov = mouseX in r[0]..r[2] && mouseY in r[1]..r[3]
            UiRecorder.popOutIcon(r[0].toFloat(), r[1].toFloat(), (r[2] - r[0]).toFloat(), if (hov) ACCENT else SUBTEXT_COLOR)
        }
    }

    private fun popOutIconRect(x1: Int, headerTop: Int): IntArray {
        val s = 10
        val px = x1 - s - 8
        val py = headerTop + HEADER_STRIP_H + (HEADER_H - HEADER_STRIP_H - s) / 2
        return intArrayOf(px, py, px + s, py + s)
    }

    private fun renderColumnScrollbar(ctx: GuiGraphicsExtractor, c: Column, x0: Int, x1: Int, top: Int, bot: Int) {
        val vp = bot - top
        val ms = maxScrollFor(c, vp)
        if (ms <= 0) return
        val trackX = x1 - 3
        val barH = Math.max(20, (vp.toLong() * vp / columnContentHeight(c)).toInt())
        val barY = top + ((vp - barH).toLong() * c.scroll / ms).toInt()
        UiRecorder.fillRect(trackX.toFloat(), top.toFloat(), 2f, (bot - top).toFloat(), 0xFF141A20.toInt())
        UiRecorder.fillRect(trackX.toFloat(), barY.toFloat(), 2f, barH.toFloat(), ACCENT)
    }

    private fun renderContent(ctx: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val cols = visibleColumns()
        val top = cyTop()
        val bot = cyBot()
        val colW = columnWidth()
        val dc = dragColumn

        renderStack(ctx, mouseX, mouseY)
        if (cols.isEmpty()) {
            val msg = "Click a tab on the left to open a column"
            sst(ctx, this.font, msg, cx0() + (cx1() - cx0() - sw(this.font, msg, 1f)) / 2, (top + bot) / 2, SUBTEXT_COLOR, 1f)
            return
        }
        UiRecorder.pushScissor((cx0() - 2).toFloat(), 0f, (right() - cx0() + 2).toFloat(), bottom().toFloat())
        try {
        for (i in cols.indices) {
            val c = cols[i]
            if (c === dc) continue
            val yOff = Math.round(columnYOffset(i, top - HEADER_H) + unfoldYOffset(c, top - HEADER_H))
            try {
                renderOneColumn(ctx, c, columnX0(i), colW, top, bot, if (dc != null) -10000 else mouseX, if (dc != null) -10000 else mouseY, yOff)
            } catch (t: Throwable) {
                FishDiag.fail("KittyMenuScreen.23", "column '${c.name}' render failed group=${c.isGroup()}", t)
            }
        }

        if (dc != null) {
            renderOneColumn(ctx, dc, dragMouseX - dragGrabDX, colW, top, bot, mouseX, mouseY)
        }
        } finally { UiRecorder.popScissor() }
    }

    private fun stackListTop(): Int = cyTop() - HEADER_H
    private fun stackListBot(): Int = cyBot()
    private fun stackPitch(): Int = STACK_TAB_H + ROW_GAP
    private fun isStackExpanded(c: Column): Boolean = c.isGroup() && c.name in expandedGroups
    private fun stackRows(c: Column): Int = 1 + (if (isStackExpanded(c)) c.children.size else 0)
    private fun stackMaxScroll(): Int = Math.max(0, columns.sumOf { stackRows(it) } * stackPitch() - ROW_GAP - (stackListBot() - stackListTop()))
    private fun stackX0(): Int = left() + MARGIN
    private fun stackRowY(row: Int): Int = stackListTop() + row * stackPitch() - stackScroll
    private fun stackTabY(i: Int): Int {
        var row = 0
        for (k in 0 until i) row += stackRows(columns[k])
        return stackRowY(row)
    }
    // drop index counts top-level columns, skipping the dragged one
    private fun stackDropIndex(): Int {
        val r = (stackDragY - stackGrabDY + stackPitch() / 2 - stackListTop() + stackScroll) / stackPitch()
        var acc = 0
        var idx = 0
        for (c in columns) {
            if (c === stackDragCol) continue
            if (r <= acc) break
            acc += stackRows(c)
            idx++
        }
        return idx.coerceIn(0, columns.size - 1)
    }

    private fun stackTabLabel(c: Column): String = if (c.isGroup()) c.name + " +" + (c.children.size - 1) else c.name

    // (group/column, child index or -1)
    private fun stackHitAt(mx: Int, my: Int): Pair<Column, Int>? {
        if (mx < stackX0() || mx > stackX0() + STACK_W) return null
        if (my < stackListTop() || my > stackListBot()) return null
        var row = 0
        for (c in columns) {
            for (k in -1 until stackRows(c) - 1) {
                val y = stackRowY(row++)
                if (my >= y && my < y + STACK_TAB_H) return c to k
            }
        }
        return null
    }

    private fun stackTabAt(mx: Int, my: Int): Column? = stackHitAt(mx, my)?.takeIf { it.second < 0 }?.first

    private fun openGroupChild(g: Column, k: Int) {
        g.activeChild = k.coerceIn(0, g.children.size - 1)
        frameVisibleColumns = null
        if (isFolded(g)) { toggleFold(g); return }
        val idx = visibleColumns().indexOf(g)
        if (idx >= 0) hScroll = Mth.clamp(idx * (columnWidth() + COLUMN_GUTTER), 0, maxHScroll())
    }

    private fun renderStack(ctx: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        stackScroll = Mth.clamp(stackScroll, 0, stackMaxScroll())
        val x0 = stackX0()
        val lt = stackListTop()
        val lb = stackListBot()
        val ms = stackMaxScroll()
        val tx0 = x0
        val tw = STACK_W - (if (ms > 0) 6 else 0)
        val dragging = stackDragCol
        UiRecorder.pushScissor(x0.toFloat(), lt.toFloat(), STACK_W.toFloat(), (lb - lt).toFloat())
        try {
            val live = dragging != null && dragMoved
            val gap = if (live) stackDropIndex() else -1
            var slot = 0
            var idx = 0
            fun ease(key: String, target: Double, from: Double = target): Int {
                val cur = stackAnimY[key] ?: from
                var ny = cur + (target - cur) * 0.35
                if (Math.abs(target - ny) < 0.5) ny = target
                stackAnimY[key] = ny
                return Math.round(ny).toInt()
            }
            for (c in columns) {
                if (live && c === dragging) continue
                if (idx++ == gap) slot++
                val gy = ease(c.name, stackRowY(slot++).toDouble())
                drawStackTab(ctx, c, tx0, gy, tw, mouseX, mouseY)
                if (isStackExpanded(c)) for ((k, ch) in c.children.withIndex()) {
                    val sy = ease(c.name + "\u0000" + ch.name, stackRowY(slot++).toDouble(), gy.toDouble())
                    drawStackSubTab(ctx, ch, k == c.activeChild && !isFolded(c), tx0 + STACK_SUB_INDENT, sy, tw - STACK_SUB_INDENT, mouseX, mouseY)
                }
            }
            if (live) {
                val dy = stackDragY - stackGrabDY
                stackAnimY[dragging!!.name] = dy.toDouble()
                drawStackTab(ctx, dragging, tx0, dy, tw, mouseX, mouseY)
            }
        } finally { UiRecorder.popScissor() }

        if (ms > 0) {
            val vp = lb - lt
            val barH = Math.max(20, (vp.toLong() * vp / (vp + ms)).toInt())
            val barY = lt + ((vp - barH).toLong() * stackScroll / ms).toInt()
            val trackX = x0 + STACK_W - 2
            UiRecorder.fillRect(trackX.toFloat(), lt.toFloat(), 2f, vp.toFloat(), 0xFF141A20.toInt())
            UiRecorder.fillRect(trackX.toFloat(), barY.toFloat(), 2f, barH.toFloat(), ACCENT)
        }
    }

    private fun drawStackTab(ctx: GuiGraphicsExtractor, c: Column, x: Int, y: Int, w: Int, mouseX: Int, mouseY: Int) {
        val open = !isFolded(c)
        UiRecorder.dropShadow(x.toFloat(), y.toFloat(), w.toFloat(), STACK_TAB_H.toFloat(), 4f, 6f, 0x50000000)
        roundedRect(ctx, x, y, w, STACK_TAB_H, 4, currentCardBg())
        roundedRect(ctx, x, y, w, STACK_TAB_H, 4, if (open) ROW_ENABLED else ROW_BUTTON)
        if (stackDragCol == null && mouseX in x..x + w && mouseY >= y && mouseY < y + STACK_TAB_H) roundedRect(ctx, x, y, w, STACK_TAB_H, 4, ROW_HOVER)
        val cy = y + STACK_TAB_H / 2
        if (open) disc(ctx, x + 9, cy, 3, ACCENT)
        else roundedRectRing(ctx, x + 6, cy - 3, 6, 6, 3, 1, 0, SUBTEXT_COLOR)
        sst(ctx, this.font, ellipsize(stackTabLabel(c), w - 38), x + 18, y + (STACK_TAB_H - 10) / 2, if (open) TEXT_COLOR else SUBTEXT_COLOR, 1.1f)
        drawChevron(ctx, x + w - 12, cy, if (c.isGroup()) isStackExpanded(c) else open, if (open) TEXT_COLOR else CHEVRON_COLOR)
    }

    private fun drawStackSubTab(ctx: GuiGraphicsExtractor, c: Column, active: Boolean, x: Int, y: Int, w: Int, mouseX: Int, mouseY: Int) {
        roundedRect(ctx, x, y, w, STACK_TAB_H, 4, currentCardBg())
        roundedRect(ctx, x, y, w, STACK_TAB_H, 4, ROW_BUTTON)
        if (stackDragCol == null && mouseX in x..x + w && mouseY >= y && mouseY < y + STACK_TAB_H) roundedRect(ctx, x, y, w, STACK_TAB_H, 4, ROW_HOVER)
        val cy = y + STACK_TAB_H / 2
        if (active) disc(ctx, x + 9, cy, 3, ACCENT)
        else roundedRectRing(ctx, x + 6, cy - 3, 6, 6, 3, 1, 0, SUBTEXT_COLOR)
        sst(ctx, this.font, ellipsize(c.name, w - 24), x + 18, y + (STACK_TAB_H - 10) / 2, if (active) TEXT_COLOR else SUBTEXT_COLOR, 1.0f)
    }

    private fun renderOneColumn(ctx: GuiGraphicsExtractor, c: Column, x0: Int, colW: Int, top: Int, bot: Int, mouseX: Int, mouseY: Int, yOffset: Int = 0) {
        val x1 = x0 + colW

        if (c.isGroup()) {
            val dragged = if (dragTabParent === c) dragTabChild else null
            for (seg in stackSegments(c, top - HEADER_H, bot)) {
                if (seg.col === dragged) continue
                renderColumnBlock(ctx, seg.col, x0, x1, seg.segTop + yOffset, seg.segBot + yOffset, mouseX, mouseY, showPopOut = true)
            }
            if (dragged != null) {
                renderColumnBlock(ctx, dragged, x0, x1, dragTabMouseY - dragTabGrabDY, bot, mouseX, mouseY)
            }
            return
        }

        renderColumnBlock(ctx, c, x0, x1, top - HEADER_H + yOffset, bot + yOffset, mouseX, mouseY)
    }

    private fun renderColumnBlock(ctx: GuiGraphicsExtractor, c: Column, x0: Int, x1: Int, headerTop: Int, bandBot: Int, mouseX: Int, mouseY: Int, showPopOut: Boolean = false) {
        val bodyTop = headerTop + HEADER_H
        val colBottom = Math.min(bodyTop + columnContentHeight(c), bandBot)

        renderColumnCard(ctx, c, x0, x1, headerTop, colBottom, mouseX, mouseY, showPopOut)

        UiRecorder.pushScissor(x0.toFloat(), bodyTop.toFloat(), (x1 - x0).toFloat(), (colBottom - bodyTop).toFloat())
        for (rl in layoutColumn(c, c.scroll, bodyTop)) {
            if (rl.rowBottom > bodyTop && rl.rowTop < colBottom) {
                try {
                    renderRow(ctx, rl.feature, x0, x1, rl.rowTop, mouseX, mouseY)
                } catch (t: Throwable) {
                    FishDiag.fail("KittyMenuScreen.21", "row '${rl.feature.name}' in '${c.name}' render failed", t)
                }
            }
            val animH = rl.subBottom - rl.subTop
            if (animH > 0 && rl.subBottom > bodyTop && rl.subTop < colBottom) {
                renderSubPanel(ctx, rl.feature, x0, x1, rl.subTop, animH, mouseX, mouseY)
            }
        }
        UiRecorder.popScissor()

        renderColumnScrollbar(ctx, c, x0, x1, bodyTop, colBottom)
    }

    private fun ellipsize(text: String, maxW: Int, scale: Float = 1f): String {
        if (sw(this.font, text, scale) <= maxW) return text
        val n = TextFit.prefixLength(text, "…", maxW.toFloat(), 1) { sw(this.font, it, scale).toFloat() }
        return text.substring(0, n) + "…"
    }

    private fun renderRow(ctx: GuiGraphicsExtractor, f: Feature, x0: Int, x1: Int, top: Int, mouseX: Int, mouseY: Int) {
        val on = f.hasMaster() && f.get!!()
        val inView = mouseY >= cyTop() && mouseY <= cyBot()
        val hover = inView && mouseX >= x0 && mouseX <= x1 && mouseY >= top && mouseY <= top + ROW_H

        val bx = (x0 + 2).toFloat(); val bw = (x1 - x0 - 4).toFloat()
        if ((ROW_BUTTON ushr 24) != 0) UiRecorder.fillRoundedRect(bx, top.toFloat(), bw, ROW_H.toFloat(), ROW_RADIUS, ROW_BUTTON)
        if (on) UiRecorder.fillRoundedRect(bx, top.toFloat(), bw, ROW_H.toFloat(), ROW_RADIUS, ROW_ENABLED)
        if (hover) UiRecorder.fillRoundedRect(bx, top.toFloat(), bw, ROW_H.toFloat(), ROW_RADIUS, ROW_HOVER)
        if (on) UiRecorder.fillPillBar((x0 + 2).toFloat(), (top + 3).toFloat(), 2f, (ROW_H - 6).toFloat(), ACCENT)

        var label = f.name
        val maxTextW = x1 - x0 - 20
        if (stw(this.font, label) > maxTextW) {
            while (label.length > 1 && stw(this.font, "$label…") > maxTextW) label = label.substring(0, label.length - 1)
            label = "$label…"
        }
        UiRecorder.text(label, (x0 + 10).toFloat(), (top + (ROW_H - 8) / 2).toFloat(), NVG_BASE_TEXT_SIZE, if (on) TEXT_COLOR else SUBTEXT_COLOR)
        if (hover) {
            val d = descFor(f.name)
            if (d.isNotEmpty()) { hoverDesc = d; hoverDescX = x1 + 8; hoverDescY = top }
        }

        if (f.sub.isNotEmpty()) {
            drawChevron(ctx, x1 - 14, top + ROW_H / 2 - 2, f.expanded(), if (f.expanded()) ACCENT else CHEVRON_COLOR)
        }
    }

    private fun renderHoverTooltip(ctx: GuiGraphicsExtractor) {
        val desc = hoverDesc ?: return
        val tw = stw(this.font, desc)
        val bw = tw + 16
        val bh = 18
        val bx = Math.min(hoverDescX, right() - bw - 4)
        val by = hoverDescY
        roundedRectRing(ctx, bx, by, bw, bh, 5, 1, 0xFF14181D.toInt(), ACCENT)
        st(ctx, this.font, desc, bx + 8, by + 5, TEXT_COLOR)
    }

    private fun renderSubPanel(ctx: GuiGraphicsExtractor, f: Feature, x0: Int, x1: Int, top: Int, animatedH: Int, mouseX: Int, mouseY: Int) {
        val animating = f.expandAnim.isAnimating()
        if (animating) UiRecorder.pushScissor(x0.toFloat(), top.toFloat(), (x1 - x0).toFloat(), animatedH.toFloat())

        val subH = f.naturalSubHeight()
        UiRecorder.fillRect(x0.toFloat(), top.toFloat(), (x1 - x0).toFloat(), subH.toFloat(), SUBROW_BG)
        val leftX = x0 + 14
        val rightX = x1 - 12
        var sy = top + 6
        for (s in f.sub) {
            if (s.hiddenByGate()) continue
            val sh = s.getHeight()
            if (s !is SubcategoryHeader && s !is LabelSetting && s !is InputSetting && s !is SliderIntSetting && s !is SliderDoubleSetting &&
                s !is InputIntSetting && s !is InputDoubleSetting && s !is ColorPickerSetting) {
                val labelH = if (s is DropdownSetting<*>) ITEM_HEIGHT else sh
                st(ctx, this.font, s.name, leftX + 2, sy + (labelH - 8) / 2, TEXT_COLOR)
            }
            try {
                s.render(ctx, leftX, rightX, sy, mouseX, mouseY, this.font)
            } catch (t: Throwable) {
                FishDiag.fail("KittyMenuScreen.22", "setting '${s.name}' (${s.javaClass.simpleName}) in '${f.name}' render failed", t)
            }
            sy += sh
        }

        if (animating) UiRecorder.popScissor()
    }

    private fun hovBtn(mx: Int, my: Int, x: Int, y: Int, w: Int, h: Int): Boolean {
        return mx >= x && mx <= x + w && my >= y && my <= y + h
    }

    override fun mouseClicked(click: MouseButtonEvent, bl: Boolean): Boolean =
        try {
            clickInner(click, bl)
        } catch (t: Throwable) {
            FishDiag.fail("KittyMenuScreen.12", "click failed at ${click.x()},${click.y()} button=${click.button()} search='$searchText'", t)
            true
        }

    private fun clickInner(click: MouseButtonEvent, bl: Boolean): Boolean {
        if (anyColumnAnimating()) return true

        val mx = vx(click.x())
        val my = vx(click.y())
        val btn = click.button()

        val cap = capturingKeybind
        if (cap != null) {
            cap.applyKey(InputConstants.Type.MOUSE.getOrCreate(btn))
            capturingKeybind = null
            return true
        }

        val prevInput = activeInput
        if (prevInput is InputSetting && prevInput.textField != null) prevInput.textField!!.setFocused(false)
        if (prevInput is ColorPickerSetting) prevInput.hexField?.setFocused(false)
        activeInput = null

        val swW = 190
        val swH = 24
        val sx = (right() - swW) / 2
        val sy0 = bottom() - BOTTOM_RESERVE + (BOTTOM_RESERVE - swH) / 2 - 8
        searchFocused = mx >= sx && mx <= sx + swW && my >= sy0 && my <= sy0 + swH
        searchField?.setFocused(searchFocused)
        if (searchFocused) return true

        val rects = topBarButtonRects()
        if (hovBtn(mx, my, rects[0][0], rects[0][1], rects[0][2], rects[0][3])) { KittyConfig.get().guiStyle = KittyConfig.GuiStyle.PANELS; KittyConfig.save(); Minecraft.getInstance().gui.setScreen(com.exkor.kittyaddon.gui.ClickGui()); return true }
        if (hovBtn(mx, my, rects[1][0], rects[1][1], rects[1][2], rects[1][3])) { KittyConfig.save(); com.exkor.kittyaddon.fm.FishHudEditor.open(this); return true }
        if (hovBtn(mx, my, rects[2][0], rects[2][1], rects[2][2], rects[2][3])) {
            if (resetArmed) { resetAllColumns(); resetArmed = false }
            else { resetArmed = true; resetArmedAt = System.currentTimeMillis() }
            return true
        }
        if (hovBtn(mx, my, rects[3][0], rects[3][1], rects[3][2], rects[3][3])) { onClose(); return true }

        val headerTop = cyTop() - HEADER_H

        if (mx >= stackX0() && mx <= stackX0() + STACK_W && my >= headerTop && my <= cyBot()) {
            val hit = stackHitAt(mx, my)
            if (hit != null && hit.second >= 0) {
                if (btn == 0) openGroupChild(hit.first, hit.second)
                return true
            }
            val tab = hit?.first
            if (tab != null && btn == 1 && tab.isGroup()) {
                if (!expandedGroups.remove(tab.name)) expandedGroups.add(tab.name)
                stackScroll = Mth.clamp(stackScroll, 0, stackMaxScroll())
                return true
            }
            if (tab != null && btn == 0) {
                stackDragCol = tab
                stackGrabDY = my - stackTabY(columns.indexOf(tab))
                stackDragY = my
                pressX = mx; pressY = my; dragMoved = false
            }
            return true
        }

        if (searchText.isEmpty() && my >= headerTop && my < cyTop()) {
            val cols = visibleColumns()
            val colW = columnWidth()
            for (ci in cols.indices) {
                val x0 = columnX0(ci)
                val x1 = x0 + colW
                if (mx < x0 || mx > x1) continue
                dragColumn = cols[ci]
                dragColumnMerge = btn == 1
                dragGrabDX = mx - x0
                dragMouseX = mx
                pressX = mx; pressY = my; dragMoved = false
                return true
            }
        }

        if (searchText.isEmpty() && my >= cyTop() && my <= cyBot()) {
            val cols = visibleColumns()
            val colW = columnWidth()
            for (ci in cols.indices) {
                val slot = cols[ci]
                if (!slot.isGroup()) continue
                val x0 = columnX0(ci)
                val x1 = x0 + colW
                if (mx < x0 || mx > x1) continue
                for (seg in stackSegments(slot, cyTop() - HEADER_H, cyBot())) {
                    if (my < seg.segTop || my >= seg.bodyTop) continue
                    val pr = popOutIconRect(x1, seg.segTop)
                    if (mx in pr[0]..pr[2] && my in pr[1]..pr[3]) {
                        popOutChild(slot, seg.col)
                        return true
                    }
                    dragTabParent = slot
                    dragTabChild = seg.col
                    dragTabGrabDY = my - seg.segTop
                    dragTabMouseX = mx
                    dragTabMouseY = my
                    dragTabRightClick = btn == 1
                    pressX = mx; pressY = my; dragMoved = false
                    return true
                }
                break
            }
        }

        if (my >= cyTop() && my <= cyBot()) {
            val cols = visibleColumns()
            val colW = columnWidth()
            for (ci in cols.indices) {
                val slot = cols[ci]
                val x0 = columnX0(ci)
                val x1 = x0 + colW
                if (mx < x0 || mx > x1) continue

                if (slot.isGroup()) {
                    for (seg in stackSegments(slot, cyTop() - HEADER_H, cyBot())) {
                        if (my < seg.bodyTop || my > seg.segBot) continue
                        return handleRowClick(seg.col, x0, x1, mx, my, btn, seg.bodyTop)
                    }
                    return true
                }
                return handleRowClick(slot, x0, x1, mx, my, btn, cyTop())
            }
            return true
        }
        return super.mouseClicked(click, bl)
    }

    private fun popOutChild(parent: Column, child: Column) {
        val idx = columns.indexOf(parent)
        FishDiag.check(idx >= 0, "KittyMenuScreen.24") { "pop-out parent '${parent.name}' not in columns" }
        parent.children.remove(child)
        collapseIfNeeded(parent)
        columns.add(if (idx >= 0) idx + 1 else columns.size, child)
        saveColumnOrder()
    }

    private fun handleRowClick(col: Column, x0: Int, x1: Int, mx: Int, my: Int, btn: Int, topY: Int): Boolean {
        for (rl in layoutColumn(col, col.scroll, topY)) {
            val f = rl.feature
            if (my >= rl.rowTop && my <= rl.rowBottom) {
                if (f.hasMaster()) {
                    if (btn == 1 && f.sub.isNotEmpty()) f.toggleExpanded()
                    else try { f.set!!(!f.get!!()) } catch (t: Throwable) { FishDiag.fail("KittyMenuScreen.13", "toggle '${f.name}' failed", t) }
                } else if (f.sub.isNotEmpty()) {
                    f.toggleExpanded()
                }
                return true
            }
            val subH = rl.subBottom - rl.subTop
            if (subH > 0 && my >= rl.subTop && my <= rl.subBottom) {
                val leftX = x0 + 14
                val rightX = x1 - 12
                var ssy = rl.subTop + 6
                for (s in f.sub) {
                    if (s.hiddenByGate()) continue
                    val sh = s.getHeight()
                    if (my >= ssy && my <= ssy + sh) {
                        if (s is InputSetting || s is InputIntSetting || s is InputDoubleSetting || s is ColorPickerSetting) {
                            activeInput = s
                        }
                    }
                    val clicked = try {
                        s.onClick(mx, my, leftX, rightX, ssy, btn)
                    } catch (t: Throwable) {
                        FishDiag.fail("KittyMenuScreen.14", "setting '${s.name}' (${s.javaClass.simpleName}) in '${f.name}' click failed", t)
                        true
                    }
                    if (clicked) {
                        if (s is KeybindSetting && s.capturing) capturingKeybind = s
                        return true
                    }
                    if (s is SliderIntSetting || s is SliderDoubleSetting) {
                        val slx = leftX + 2
                        val slw = rightX - leftX - 4
                        val sly = ssy + SLIDER_CTRL_Y
                        if (mx >= slx && mx <= slx + slw && my >= sly - 4 && my <= sly + SLIDER_H + 4) {
                            activeSlider = s; activeSliderX = slx; activeSliderW = slw; s.onDrag(mx, slx, slw); return true
                        }
                    }
                    ssy += sh
                }
                return true
            }
        }
        return true
    }

    private fun handleRowScroll(col: Column, x0: Int, x1: Int, mx: Int, my: Int, dir: Int, topY: Int): Boolean {
        for (rl in layoutColumn(col, col.scroll, topY)) {
            val f = rl.feature
            val subH = rl.subBottom - rl.subTop
            if (subH > 0 && my >= rl.subTop && my <= rl.subBottom) {
                val leftX = x0 + 14
                val rightX = x1 - 12
                var ssy = rl.subTop + 6
                for (s in f.sub) {
                    if (s.hiddenByGate()) continue
                    val sh = s.getHeight()
                    if (my >= ssy && my <= ssy + sh && s.onScroll(mx, my, leftX, rightX, ssy, dir)) return true
                    ssy += sh
                }
                return false
            }
        }
        return false
    }

    override fun mouseDragged(click: MouseButtonEvent, deltaX: Double, deltaY: Double): Boolean =
        try {
            dragInner(click, deltaX, deltaY)
        } catch (t: Throwable) {
            FishDiag.fail("KittyMenuScreen.15", "drag failed slider=${activeSlider?.name} column=${dragColumn?.name} tab=${dragTabChild?.name}", t)
            true
        }

    private fun dragInner(click: MouseButtonEvent, deltaX: Double, deltaY: Double): Boolean {
        val slider = activeSlider
        if (slider != null) { slider.onDrag(vx(click.x()), activeSliderX, activeSliderW); return true }
        if (!dragMoved && (dragColumn != null || dragTabChild != null || stackDragCol != null)) {
            if (Math.abs(vx(click.x()) - pressX) >= DRAG_THRESHOLD || Math.abs(vx(click.y()) - pressY) >= DRAG_THRESHOLD) dragMoved = true
        }
        if (stackDragCol != null) {
            stackDragY = vx(click.y())
            return true
        }
        val dc = dragColumn
        if (dc != null) {
            dragMouseX = vx(click.x())
            if (!dragColumnMerge && dragMoved) updateDragReorder(dc)
            return true
        }
        val tc = dragTabChild
        if (tc != null) {
            dragTabMouseX = vx(click.x())
            dragTabMouseY = vx(click.y())
            if (!dragTabRightClick && dragMoved) {
                val tp = dragTabParent
                if (tp != null) updateTabDragReorder(tp, tc)
            }
            return true
        }
        return super.mouseDragged(click, deltaX, deltaY)
    }

    override fun mouseReleased(click: MouseButtonEvent): Boolean =
        try {
            releaseInner(click)
        } catch (t: Throwable) {
            FishDiag.fail("KittyMenuScreen.16", "release failed column=${dragColumn?.name} tab=${dragTabChild?.name} merge=$dragColumnMerge", t)
            dragColumn = null; dragTabParent = null; dragTabChild = null
            true
        }

    private fun releaseInner(click: MouseButtonEvent): Boolean {
        activeSlider = null

        val sc = stackDragCol
        if (sc != null) {
            if (dragMoved) {
                val target = stackDropIndex()
                columns.remove(sc)
                columns.add(target.coerceAtMost(columns.size), sc)
                saveColumnOrder()
                frameVisibleColumns = null
            } else {
                toggleFold(sc)
            }
            stackDragCol = null
        }

        val dc = dragColumn
        if (dc != null && !dragMoved) {
            // plain click on a header folds it
            if (!dragColumnMerge) toggleFold(dc)
            dragColumn = null
            dragColumnMerge = false
        }
        if (dc != null && dragColumn != null) {
            if (dragColumnMerge) {
                val over = headerColumnAt(vx(click.x()), vx(click.y()))
                if (over != null && over !== dc) {
                    columns.remove(dc)
                    mergeInto(over, dc)
                }
            }
            dragColumn = null
            dragColumnMerge = false
            saveColumnOrder()
        }

        val tp = dragTabParent
        val tc = dragTabChild
        if (tc != null) {
            if (dragTabRightClick && dragMoved) {
                val mx = vx(click.x())
                val my = vx(click.y())
                val over = headerColumnAt(mx, my)
                if (over != null && over !== tp) {
                    tp?.children?.remove(tc)
                    mergeInto(over, tc)
                    if (tp != null) collapseIfNeeded(tp)
                } else if (over == null) {
                    tp?.children?.remove(tc)
                    if (tp != null) collapseIfNeeded(tp)
                    insertAtNearestSlot(tc, mx)
                }
            }
            dragTabParent = null
            dragTabChild = null
            dragTabRightClick = false
            saveColumnOrder()
        }
        dragMoved = false

        return super.mouseReleased(click)
    }

    private fun updateDragReorder(dc: Column) {
        val cols = visibleColumns()
        val colW = columnWidth()
        val floatCenter = (dragMouseX - dragGrabDX) + colW / 2
        val curIdx = columns.indexOf(dc)
        if (!FishDiag.check(curIdx >= 0, "KittyMenuScreen.25") { "dragged column '${dc.name}' not in columns" }) return
        var targetIdx = curIdx
        var bestDist = Int.MAX_VALUE
        for (ci in cols.indices) {
            val center = columnX0(ci) + colW / 2
            val dist = Math.abs(center - floatCenter)
            if (dist < bestDist) { bestDist = dist; targetIdx = columns.indexOf(cols[ci]) }
        }
        if (targetIdx != curIdx && targetIdx >= 0) {
            columns.removeAt(curIdx)
            columns.add(targetIdx, dc)
        }
    }

    private fun updateTabDragReorder(parent: Column, child: Column) {
        val segs = stackSegments(parent, cyTop() - HEADER_H, cyBot())
        if (segs.isEmpty()) return
        val draggedH = HEADER_H + columnContentHeight(child)
        val floatCenter = (dragTabMouseY - dragTabGrabDY) + draggedH / 2
        val curIdx = parent.children.indexOf(child)
        if (!FishDiag.check(curIdx >= 0, "KittyMenuScreen.26") { "dragged tab '${child.name}' not in group '${parent.name}'" }) return
        var targetIdx = curIdx
        var bestDist = Int.MAX_VALUE
        for (i in segs.indices) {
            val center = (segs[i].segTop + segs[i].segBot) / 2
            val dist = Math.abs(center - floatCenter)
            if (dist < bestDist) { bestDist = dist; targetIdx = i }
        }
        if (targetIdx != curIdx) {
            parent.children.removeAt(curIdx)
            parent.children.add(targetIdx, child)
        }
    }

    private fun headerColumnAt(mx: Int, my: Int): Column? {
        if (my < cyTop() - HEADER_H || my > cyBot()) return null
        val cols = visibleColumns()
        val colW = columnWidth()
        for (ci in cols.indices) {
            val x0 = columnX0(ci)
            val x1 = x0 + colW
            if (mx in x0..x1) return cols[ci]
        }
        return null
    }

    private fun mergeInto(target: Column, incoming: Column) {
        if (!target.isGroup()) target.children.add(target)
        val toAdd = if (incoming.isGroup()) ArrayList(incoming.children) else listOf(incoming)
        incoming.children.clear()
        for (m in toAdd) if (m !in target.children) target.children.add(m)
        target.activeChild = 0
    }

    private fun collapseIfNeeded(parent: Column) {
        if (parent.children.size == 1) {
            val survivor = parent.children[0]
            parent.children.clear()
            val idx = columns.indexOf(parent)
            FishDiag.check(idx >= 0, "KittyMenuScreen.27") { "collapsing group '${parent.name}' not in columns" }
            if (idx >= 0) columns[idx] = survivor
        } else if (parent.activeChild >= parent.children.size) {
            parent.activeChild = 0
        }
    }

    private fun insertAtNearestSlot(newCol: Column, mx: Int) {
        val cols = visibleColumns()
        if (cols.isEmpty()) { columns.add(newCol); return }
        val colW = columnWidth()
        var bestIdx = columns.size
        var bestDist = Int.MAX_VALUE
        for (ci in cols.indices) {
            val center = columnX0(ci) + colW / 2
            val dist = Math.abs(center - mx)
            if (dist < bestDist) { bestDist = dist; bestIdx = columns.indexOf(cols[ci]) }
        }
        columns.add(bestIdx, newCol)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean =
        try {
            scrollInner(mouseX, mouseY, horizontalAmount, verticalAmount)
        } catch (t: Throwable) {
            FishDiag.fail("KittyMenuScreen.17", "scroll failed at $mouseX,$mouseY", t)
            true
        }

    private fun scrollInner(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        if (anyColumnAnimating()) return true

        val shiftDown = Minecraft.getInstance().hasShiftDown()

        val mouseX = vx(mouseX).toDouble()
        val mouseY = vx(mouseY).toDouble()
        if (mouseX >= stackX0() && mouseX <= stackX0() + STACK_W && mouseY >= cyTop() - HEADER_H && mouseY <= cyBot()) {
            stackScroll = Mth.clamp((stackScroll - verticalAmount * 18).toInt(), 0, stackMaxScroll())
            return true
        }
        val cols = visibleColumns()
        val colW = columnWidth()
        if (horizontalAmount == 0.0 && !shiftDown && mouseY >= cyTop()) {
            val dir = if (verticalAmount > 0) -1 else 1
            for (i in cols.indices) {
                val x0 = columnX0(i)
                val x1 = x0 + colW
                if (mouseX < x0 || mouseX > x1) continue
                val slot = cols[i]
                if (slot.isGroup()) {
                    for (seg in stackSegments(slot, cyTop() - HEADER_H, cyBot())) {
                        if (mouseY < seg.bodyTop || mouseY > seg.segBot) continue
                        if (handleRowScroll(seg.col, x0, x1, mouseX.toInt(), mouseY.toInt(), dir, seg.bodyTop)) return true
                    }
                } else if (handleRowScroll(slot, x0, x1, mouseX.toInt(), mouseY.toInt(), dir, cyTop())) {
                    return true
                }
            }
            for (i in cols.indices) {
                val x0 = columnX0(i)
                val x1 = x0 + colW
                if (mouseX < x0 || mouseX > x1) continue
                val slot = cols[i]
                if (slot.isGroup()) {
                    for (seg in stackSegments(slot, cyTop() - HEADER_H, cyBot())) {
                        if (mouseY < seg.bodyTop || mouseY > seg.segBot) continue
                        val vp = seg.segBot - seg.bodyTop
                        if (maxScrollFor(seg.col, vp) <= 0) break
                        seg.col.scroll = Mth.clamp((seg.col.scroll - verticalAmount * 18).toInt(), 0, maxScrollFor(seg.col, vp))
                        return true
                    }
                    break
                }
                val colBottom = Math.min(cyTop() + columnContentHeight(slot), cyBot())
                if (mouseY <= colBottom) {
                    if (maxScrollFor(slot, colBottom - cyTop()) <= 0) break
                    slot.scroll = Mth.clamp((slot.scroll - verticalAmount * 18).toInt(), 0, maxScrollFor(slot, colBottom - cyTop()))
                    return true
                }
            }
        }

        val amount = if (horizontalAmount != 0.0) horizontalAmount else verticalAmount
        hScroll = Mth.clamp((hScroll - amount * 24).toInt(), 0, maxHScroll())
        return true
    }

    private fun resetAllColumns() {
        for (c in columns) {
            val targets = if (c.isGroup()) c.children else listOf(c)
            for (t in targets) for (f in t.features) {
                try {
                    if (f.hasMaster() && f.get!!()) f.set!!(false)
                } catch (e: Throwable) {
                    FishDiag.fail("KittyMenuScreen.28", "reset '${f.name}' in '${t.name}' failed", e)
                }
            }
        }
    }

    override fun keyPressed(input: KeyEvent): Boolean =
        try {
            keyInner(input)
        } catch (t: Throwable) {
            FishDiag.fail("KittyMenuScreen.18", "key ${input.key()} failed capturing=${capturingKeybind?.name} input=${activeInput?.name}", t)
            capturingKeybind = null
            true
        }

    private fun keyInner(input: KeyEvent): Boolean {
        val cap = capturingKeybind
        if (cap != null) {
            cap.applyKey(
                if (input.key() == InputConstants.KEY_ESCAPE) InputConstants.UNKNOWN
                else InputConstants.getKey(input)
            )
            capturingKeybind = null
            return true
        }
        val ai = activeInput
        if (ai is InputSetting && ai.textField != null) { ai.textField!!.keyPressed(input); return true }
        if (ai is InputIntSetting && ai.textField != null) { ai.textField!!.keyPressed(input); return true }
        if (ai is InputDoubleSetting && ai.textField != null) { ai.textField!!.keyPressed(input); return true }
        if (ai is ColorPickerSetting && ai.hexField != null && ai.hexField!!.isFocused) { ai.hexField!!.keyPressed(input); return true }
        if (searchFocused && searchField != null) { searchField!!.keyPressed(input); return true }
        return super.keyPressed(input)
    }

    override fun charTyped(input: CharacterEvent): Boolean =
        try {
            charInner(input)
        } catch (t: Throwable) {
            FishDiag.fail("KittyMenuScreen.19", "char input failed for setting '${activeInput?.name}'", t)
            true
        }

    private fun charInner(input: CharacterEvent): Boolean {
        val ai = activeInput
        if (ai is InputSetting && ai.textField != null) {
            ai.textField!!.charTyped(input); ai.setter(ai.textField!!.value); return true
        }
        if (ai is InputIntSetting && ai.textField != null) { ai.textField!!.charTyped(input); return true }
        if (ai is InputDoubleSetting && ai.textField != null) { ai.textField!!.charTyped(input); return true }
        if (ai is ColorPickerSetting && ai.hexField != null && ai.hexField!!.isFocused) { ai.hexField!!.charTyped(input); return true }
        if (searchFocused && searchField != null) {
            searchField!!.charTyped(input); searchText = searchField!!.value; for (c in columns) c.scroll = 0; return true
        }
        return super.charTyped(input)
    }

        private var paintCount = 0

    override fun paintUiOverlay() {
        paintCount++
        try {
            UiRenderer.paint(this.width, this.height, UiScale.factor())
        } catch (t: Throwable) {
            FishDiag.fail("KittyMenuScreen.20", "UI overlay paint failed ${this.width}x${this.height} frame=$paintCount", t)
        }
    }

    override fun isPauseScreen(): Boolean = false

    override fun onClose() {
        requestClose()
    }

    class Column(val name: String) {
        var subtitle: String? = null
        fun sub(): String? = subtitle ?: COLUMN_SUBTITLES[name]
        val features: MutableList<Feature> = ArrayList()
        var scroll = 0

        val children: MutableList<Column> = ArrayList()
        var activeChild: Int = 0

        fun isGroup(): Boolean = children.isNotEmpty()
    }

    class Feature(val name: String, val get: (() -> Boolean)?, val set: ((Boolean) -> Unit)?) {
        constructor(name: String, prop: KMutableProperty0<Boolean>) : this(name, { prop.get() }, { prop.set(it) })

        val sub: MutableList<Setting> = ArrayList()
        val expandAnim = Easing.Anim(250)
        fun hasMaster(): Boolean = get != null && set != null

        fun expanded(): Boolean = expandAnim.target()
        fun toggleExpanded() { expandAnim.setTarget(!expandAnim.target()) }
        fun naturalSubHeight(): Int {
            if (sub.isEmpty()) return 0
            var total = 0
            for (s in sub) if (!s.hiddenByGate()) total += s.getHeight()
            if (total == 0) return 0
            return total + 10
        }
        fun animatedSubHeight(): Int {
            val natural = naturalSubHeight()
            return if (natural == 0) 0 else Math.round(natural * expandAnim.progress())
        }
    }

    abstract class Setting(var name: String, var description: String) {
        var gate: (() -> Boolean)? = null
        fun hiddenByGate(): Boolean = gate?.let { !it() } ?: false
        fun gatedBy(pred: () -> Boolean): Setting { gate = pred; return this }

        abstract fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, settingY: Int, mouseX: Int, mouseY: Int, tr: Font)
        open fun onClick(mx: Int, my: Int, leftX: Int, rightX: Int, settingY: Int, button: Int): Boolean = false
        open fun onScroll(mx: Int, my: Int, leftX: Int, rightX: Int, settingY: Int, dir: Int): Boolean = false
        open fun onDrag(mx: Int, sx: Int, sliderW: Int) {}
        open fun getHeight(): Int = ITEM_HEIGHT

        protected fun fit(s: String, maxW: Int): String {
            fun w(t: String) = Math.ceil(UiRecorder.textWidth(t, NVG_BASE_TEXT_SIZE * TEXT_SCALE).toDouble()).toInt()
            if (maxW <= 4 || w(s) <= maxW) return s
            val n = TextFit.prefixLength(s, "…", maxW.toFloat(), 1) { w(it).toFloat() }
            return s.substring(0, n) + "…"
        }
    }

    class SubcategoryHeader(name: String) : Setting(name, "") {
        private fun w(t: String) = Math.ceil(UiRecorder.textWidth(t, SUBCAT_TEXT_SIZE * TEXT_SCALE).toDouble()).toInt()

        private val minLines: Int = wrap(name, MIN_COLUMN_W - 38).size

        override fun getHeight(): Int = when {
            minLines <= 1 -> SUBCAT_HEIGHT
            else -> SUBCAT_HEIGHT_2 + (minLines - 2) * 9
        }

        override fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, sy: Int, mx: Int, my: Int, tr: Font) {
            val h = getHeight()
            roundRect(ctx, leftX, sy, rightX, sy + h, 3, 0xFF11131A.toInt())
            val maxW = rightX - leftX - 12
            val lines = wrap(name, maxW)
            if (lines.size <= 1) {
                stBold(ctx, tr, lines.getOrElse(0) { name }, leftX + 6, sy + (h - 8) / 2, ACCENT)
            } else {
                for ((i, l) in lines.withIndex()) stBold(ctx, tr, l, leftX + 6, sy + 4 + i * 9, ACCENT)
            }
        }

        private fun wrap(s: String, maxW: Int): List<String> {
            if (w(s) <= maxW) return listOf(s)
            val out = ArrayList<String>()
            var line = ""
            for (word in s.split(" ")) {
                val candidate = if (line.isEmpty()) word else "$line $word"
                if (w(candidate) > maxW && line.isNotEmpty()) { out.add(line); line = word } else line = candidate
            }
            if (line.isNotEmpty()) out.add(line)
            return out
        }
    }

    class ToggleSetting(name: String, desc: String, val getter: () -> Boolean, val setter: (Boolean) -> Unit) : Setting(name, desc) {
        constructor(name: String, desc: String, prop: KMutableProperty0<Boolean>) : this(name, desc, { prop.get() }, { prop.set(it) })

        private val knobAnim = Easing.Anim(150)
        private var lastValue: Boolean? = null
        override fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, sy: Int, mx: Int, my: Int, tr: Font) {
            val on = getter()
            if (lastValue == null) { lastValue = on; knobAnim.setTarget(on) }
            else if (lastValue != on) { lastValue = on; knobAnim.setTarget(on) }
            val tx = rightX - W - 2
            val ty = sy + (ITEM_HEIGHT - H) / 2
            val hov = mx >= tx && mx <= tx + W && my >= ty && my <= ty + H
            drawTogglePill(ctx, tx, ty, W, H, on, knobAnim.progress(), hov)
        }
        override fun onClick(mx: Int, my: Int, leftX: Int, rightX: Int, sy: Int, btn: Int): Boolean {
            val tx = rightX - W - 2
            val ty = sy + (ITEM_HEIGHT - H) / 2
            if (mx >= tx && mx <= tx + W && my >= ty && my <= ty + H) {
                setter(!getter()); return true
            }
            return false
        }
        companion object { const val W = 26; const val H = 14 }
    }

    class SliderIntSetting(name: String, desc: String, val getter: () -> Int, val setter: (Int) -> Unit, val min: Int, val max: Int, val step: Int = 1) : Setting(name, desc) {
        constructor(name: String, desc: String, prop: KMutableProperty0<Int>, min: Int, max: Int, step: Int = 1) : this(name, desc, { prop.get() }, { prop.set(it) }, min, max, step)

        init {
            FishDiag.check(max > min, "KittyMenuScreen.31") { "int slider '$name' has empty range $min..$max" }
        }

        private fun snap(v: Int): Int {
            if (step <= 1) return v.coerceIn(min, max)
            return (min + Math.round((v - min).toFloat() / step) * step).coerceIn(min, max)
        }

        override fun getHeight(): Int = SLIDER_ROW_H
        override fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, sy: Int, mx: Int, my: Int, tr: Font) {
            st(ctx, tr, name, leftX + 2, sy + 2, TEXT_COLOR)
            val slx = leftX + 2
            val slw = rightX - leftX - 4
            val sly = sy + SLIDER_CTRL_Y
            val pct = (getter() - min).toFloat() / (max - min)
            pill(ctx, slx, sly, slx + slw, sly + SLIDER_H, SLIDER_BG)
            val fillW = (slw * pct).toInt()
            if (fillW > 0) pill(ctx, slx, sly, slx + Math.max(fillW, SLIDER_H), sly + SLIDER_H, SLIDER_FILL)
            val v = getter().toString()
            st(ctx, tr, v, slx + slw - stw(tr, v), sy + 2, SUBTEXT_COLOR)
        }
        override fun onDrag(mx: Int, sx: Int, sliderW: Int) {
            val pct = Mth.clamp((mx - sx).toFloat() / sliderW, 0f, 1f)
            setter(snap(min + (pct * (max - min)).toInt()))
        }
    }

    class SliderDoubleSetting(name: String, desc: String, val getter: () -> Double, val setter: (Double) -> Unit, val min: Double, val max: Double) : Setting(name, desc) {
        constructor(name: String, desc: String, prop: KMutableProperty0<Double>, min: Double, max: Double) : this(name, desc, { prop.get() }, { prop.set(it) }, min, max)

        init {
            FishDiag.check(max > min, "KittyMenuScreen.32") { "double slider '$name' has empty range $min..$max" }
        }

        override fun getHeight(): Int = SLIDER_ROW_H
        override fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, sy: Int, mx: Int, my: Int, tr: Font) {
            st(ctx, tr, name, leftX + 2, sy + 2, TEXT_COLOR)
            val slx = leftX + 2
            val slw = rightX - leftX - 4
            val sly = sy + SLIDER_CTRL_Y
            val pct = ((getter() - min) / (max - min)).toFloat()
            pill(ctx, slx, sly, slx + slw, sly + SLIDER_H, SLIDER_BG)
            val fillW = (slw * pct).toInt()
            if (fillW > 0) pill(ctx, slx, sly, slx + Math.max(fillW, SLIDER_H), sly + SLIDER_H, SLIDER_FILL)
            val v = String.format("%.1f", getter())
            st(ctx, tr, v, slx + slw - stw(tr, v), sy + 2, SUBTEXT_COLOR)
        }
        override fun onDrag(mx: Int, sx: Int, sliderW: Int) {
            val pct = Mth.clamp((mx - sx).toFloat() / sliderW, 0f, 1f)
            setter(min + pct * (max - min))
        }
    }

    class DropdownSetting<T>(name: String, desc: String, val values: Array<T>, val getter: () -> T, val setter: (T) -> Unit) : Setting(name, desc) {
        private val expandAnim = Easing.Anim(200)
        private var expanded = false
        private var pillX = 0
        private var pillW = 0

        init {
            FishDiag.check(values.isNotEmpty(), "KittyMenuScreen.30") { "dropdown '$name' has no options" }
        }

        private fun indexOfCurrent(): Int {
            val cur = getter()
            for (i in values.indices) if (values[i] === cur || values[i] == cur) return i
            FishDiag.fail("KittyMenuScreen.29", "dropdown '$name' value '$cur' not in options")
            return 0
        }

        override fun getHeight(): Int {
            return ITEM_HEIGHT + Math.round(values.size * OPTION_H * expandAnim.progress())
        }

        override fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, sy: Int, mx: Int, my: Int, tr: Font) {
            val current = getter().toString()
            val textW = stw(tr, current)
            pillW = textW + 22
            pillX = rightX - pillW - 2
            val by = sy + (ITEM_HEIGHT - PILL_H) / 2
            val hov = mx >= pillX && mx <= pillX + pillW && my >= by && my <= by + PILL_H
            roundedRectRing(ctx, pillX, by, pillW, PILL_H, PILL_H / 2, 2, TRACK_OFF, if (hov) ACCENT_HOVER else ACCENT)
            st(ctx, tr, current, pillX + 10, by + (PILL_H - 8) / 2 - 1, TEXT_COLOR)

            val animating = expandAnim.isAnimating()
            if (expanded || animating) {
                val animH = Math.round(values.size * OPTION_H * expandAnim.progress())
                val oy = sy + ITEM_HEIGHT
                if (animating) UiRecorder.pushScissor(leftX.toFloat(), oy.toFloat(), (rightX - leftX).toFloat(), animH.toFloat())
                roundedRect(ctx, leftX + 2, oy, rightX - leftX - 4, values.size * OPTION_H, 5, SUBROW_BG)
                val curIdx = indexOfCurrent()
                for (i in values.indices) {
                    val rowY = oy + i * OPTION_H
                    val selected = i == curIdx
                    val rowHov = mx >= leftX + 2 && mx <= rightX - 2 && my >= rowY && my <= rowY + OPTION_H
                    if (rowHov) roundedRect(ctx, leftX + 4, rowY + 1, rightX - leftX - 8, OPTION_H - 2, 4, ROW_HOVER)
                    st(ctx, tr, values[i].toString(), leftX + 10, rowY + (OPTION_H - 8) / 2,
                        if (selected) ACCENT_HOVER else (if (rowHov) TEXT_COLOR else SUBTEXT_COLOR))
                    if (selected) UiRecorder.fillRect((leftX + 2).toFloat(), (rowY + 3).toFloat(), 2f, (OPTION_H - 6).toFloat(), ACCENT)
                }
                if (animating) UiRecorder.popScissor()
            }
        }

        override fun onClick(mx: Int, my: Int, leftX: Int, rightX: Int, sy: Int, btn: Int): Boolean {
            val by = sy + (ITEM_HEIGHT - PILL_H) / 2
            if (mx >= pillX && mx <= pillX + pillW && my >= by && my <= by + PILL_H) {
                if (btn == 1) {
                    setter(values[(indexOfCurrent() + 1) % values.size])
                } else {
                    expanded = !expanded
                    expandAnim.setTarget(expanded)
                }
                return true
            }
            if (expanded) {
                val oy = sy + ITEM_HEIGHT
                for (i in values.indices) {
                    val rowY = oy + i * OPTION_H
                    if (mx >= leftX && mx <= rightX && my >= rowY && my <= rowY + OPTION_H) {
                        setter(values[i])
                        expanded = false
                        expandAnim.setTarget(false)
                        return true
                    }
                }
            }
            return false
        }
    }

    open class InputSetting(name: String, desc: String, val getter: () -> String, val setter: (String) -> Unit) : Setting(name, desc) {
        constructor(name: String, desc: String, prop: KMutableProperty0<String>) : this(name, desc, { prop.get() }, { prop.set(it) })

        var textField: EditBox? = null
        var hint: String? = null
        open fun initField(tr: Font) {
            if (textField == null) {
                val tf = EditBox(tr, 0, 0, INPUT_W, INPUT_H, Component.empty())
                tf.setMaxLength(256)
                tf.value = getter()
                tf.setResponder { s -> setter(s) }
                textField = tf
            }
        }
        override fun getHeight(): Int = if (hint != null) 35 else 26
        override fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, sy: Int, mx: Int, my: Int, tr: Font) {
            initField(tr)
            st(ctx, tr, name, leftX + 2, sy + 1, TEXT_COLOR)
            val ix = leftX + 2
            val iy = sy + 11
            val fieldW = rightX - leftX - 4
            val tf = textField!!
            if (!tf.isFocused) {
                if (tf.value != getter()) tf.value = getter()
                tf.cursorPosition = 0; tf.setHighlightPos(0)
            }
            nvgTextField(tf, ix, iy, fieldW, INPUT_H)
            hint?.let { st(ctx, tr, it, leftX + 2, sy + 27, SUBTEXT_COLOR) }
        }
        override fun onClick(mx: Int, my: Int, leftX: Int, rightX: Int, sy: Int, btn: Int): Boolean {
            val ix = leftX + 2
            val iy = sy + 11
            val fieldW = rightX - leftX - 4
            if (mx >= ix && mx <= ix + fieldW && my >= iy && my <= iy + INPUT_H) {
                val tf = textField
                if (tf != null) {
                    tf.setFocused(true)
                    val len = tf.value.length
                    tf.cursorPosition = len; tf.setHighlightPos(len)
                }
                return true
            }
            return false
        }
    }

    class SoundSearchSetting(
        name: String,
        desc: String,
        private val valueGetter: () -> String,
        private val valueSetter: (String) -> Unit,
        private val volumePct: (() -> Int)? = null,
        private val pitchGetter: (() -> Double)? = null,
    ) : InputSetting(name, desc, { "" }, { }) {

        private var query = ""
        private var cacheKey: String? = null
        private var cached: List<String> = emptyList()
        private val rowRects = ArrayList<Pair<IntArray, String>>()
        private var testRect: IntArray? = null

        private fun preview() {
            val vol = (volumePct?.invoke() ?: 100).coerceIn(0, 500) / 100f
            val pit = (pitchGetter?.invoke() ?: 1.0).toFloat().coerceIn(0f, 2f)
            try {
                com.exkor.kittyaddon.fm.Misc.sendSound(com.exkor.kittyaddon.fm.SoundManager.preset(valueGetter()), vol, pit)
            } catch (t: Throwable) {
                FishDiag.fail("FishModScreen.34", "sound preview failed for '${valueGetter()}'", t)
            }
        }

        override fun initField(tr: Font) {
            if (textField == null) {
                val tf = EditBox(tr, 0, 0, INPUT_W, INPUT_H, Component.empty())
                tf.setMaxLength(128)
                tf.value = ""
                tf.setResponder { s -> query = s }
                textField = tf
            }
        }

        private fun matches(): List<String> {
            val cur = valueGetter()
            val key = "${query.trim().lowercase()}|$cur"
            cacheKey?.let { if (it == key) return cached }
            val q = query.trim().lowercase().replace(' ', '_')
            val out = if (q.isEmpty()) {
                (listOf(cur).filter { it.isNotBlank() && ':' in it } +
                    com.exkor.kittyaddon.fm.SoundManager.shortlist).distinct().take(10)
            } else {
                com.exkor.kittyaddon.fm.SoundManager.allSoundIds.asSequence()
                    .filter { it.contains(q) }
                    .sortedWith(compareBy({ !it.substringAfter(':').startsWith(q) }, { it.length }, { it }))
                    .take(10).toList()
            }
            cacheKey = key; cached = out
            return out
        }

        private fun browseList(): List<String> {
            val q = query.trim().lowercase().replace(' ', '_')
            val all = com.exkor.kittyaddon.fm.SoundManager.allSoundIds
            return if (q.isEmpty()) all.sorted()
            else all.filter { it.contains(q) }
                .sortedWith(compareBy({ !it.substringAfter(':').startsWith(q) }, { it.length }, { it }))
        }

        override fun onScroll(mx: Int, my: Int, leftX: Int, rightX: Int, sy: Int, dir: Int): Boolean {
            if (my > sy + 24) return false
            val list = browseList()
            if (list.isEmpty()) return false
            val cur = valueGetter()
            val idx = list.indexOf(cur).let { if (it < 0) list.indexOf("minecraft:$cur") else it }
            val next = if (idx < 0) (if (dir > 0) 0 else list.size - 1)
            else ((idx + dir) % list.size + list.size) % list.size
            valueSetter(list[next])
            com.exkor.kittyaddon.fm.SoundManager.play(com.exkor.kittyaddon.fm.SoundManager.preset(list[next]), 1f, 1f)
            cacheKey = null
            return true
        }

        override fun getHeight(): Int = 28 + matches().size * OPTION_H + 4

        override fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, sy: Int, mx: Int, my: Int, tr: Font) {
            initField(tr)
            st(ctx, tr, name, leftX + 2, sy + 1, TEXT_COLOR)
            val btnW = stw(tr, "Test") + 14
            val btnH = 11
            val btnX = rightX - btnW - 2
            val btnHov = mx >= btnX && mx <= btnX + btnW && my >= sy && my <= sy + btnH
            roundedRect(ctx, btnX, sy, btnW, btnH, btnH / 2, if (btnHov) ACCENT else TRACK_OFF)
            st(ctx, tr, "Test", btnX + 7, sy + 2, TEXT_COLOR)
            testRect = intArrayOf(btnX, sy, btnX + btnW, sy + btnH)
            val cur = valueGetter()
            if (cur.isNotBlank()) {
                val nameEnd = leftX + 2 + stw(tr, name) + 8
                val avail = btnX - 6 - nameEnd
                var shown = cur.removePrefix("minecraft:")
                if (stw(tr, shown) > avail) {
                    while (shown.length > 1 && stw(tr, "…$shown") > avail) shown = shown.substring(1)
                    shown = "…$shown"
                }
                if (avail >= stw(tr, "…")) st(ctx, tr, shown, btnX - 6 - stw(tr, shown), sy + 1, ACCENT_HOVER)
            }
            val ix = leftX + 2
            val iy = sy + 12
            val fieldW = rightX - leftX - 4
            nvgTextField(textField!!, ix, iy, fieldW, INPUT_H)
            rowRects.clear()
            var ry = iy + INPUT_H + 2
            for (id in matches()) {
                val hov = mx >= leftX + 2 && mx <= rightX - 2 && my >= ry && my <= ry + OPTION_H
                if (hov) roundedRect(ctx, leftX + 4, ry + 1, rightX - leftX - 8, OPTION_H - 2, 4, ROW_HOVER)
                val sel = id == cur
                val short = id.removePrefix("minecraft:")
                st(ctx, tr, short, leftX + 10, ry + (OPTION_H - 8) / 2,
                    if (sel) ACCENT_HOVER else if (hov) TEXT_COLOR else SUBTEXT_COLOR)
                rowRects.add(intArrayOf(leftX + 2, ry, rightX - 2, ry + OPTION_H) to id)
                ry += OPTION_H
            }
        }

        override fun onClick(mx: Int, my: Int, leftX: Int, rightX: Int, sy: Int, btn: Int): Boolean {
            testRect?.let { r ->
                if (mx >= r[0] && mx <= r[2] && my >= r[1] && my <= r[3]) { preview(); return true }
            }
            val ix = leftX + 2
            val iy = sy + 12
            val fieldW = rightX - leftX - 4
            if (mx >= ix && mx <= ix + fieldW && my >= iy && my <= iy + INPUT_H) {
                textField?.let { it.setFocused(true); val n = it.value.length; it.cursorPosition = n; it.setHighlightPos(n) }
                return true
            }
            for ((r, id) in rowRects) {
                if (mx >= r[0] && mx <= r[2] && my >= r[1] && my <= r[3]) {
                    valueSetter(id)
                    com.exkor.kittyaddon.fm.SoundManager.play(com.exkor.kittyaddon.fm.SoundManager.preset(id), 1f, 1f)
                    cacheKey = null
                    return true
                }
            }
            return false
        }
    }


    class LimitedInputSetting(name: String, desc: String, val maxVisible: Int, getter: () -> String, setter: (String) -> Unit) :
        InputSetting("", desc, getter, capWrapper(setter, maxVisible)) {
        val displayLabel: String = name
        override fun getHeight(): Int = ITEM_HEIGHT + 9
        override fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, sy: Int, mx: Int, my: Int, tr: Font) {
            st(ctx, tr, displayLabel, leftX + 2, sy + 1, TEXT_COLOR)
            initField(tr)
            val ix = rightX - INPUT_W - 2
            val iy = sy + 2
            nvgTextField(textField!!, ix, iy, INPUT_W, INPUT_H)
            val len = visibleLen(getter())
            val counter = "$len/$maxVisible"
            val color = if (len >= maxVisible) 0xFFFF5555.toInt() else SUBTEXT_COLOR
            st(ctx, tr, counter, leftX + 2, sy + getHeight() - 9, color)
        }
        override fun onClick(mx: Int, my: Int, leftX: Int, rightX: Int, sy: Int, btn: Int): Boolean {
            val ix = rightX - INPUT_W - 2
            val iy = sy + 2
            if (mx >= ix && mx <= ix + INPUT_W && my >= iy && my <= iy + INPUT_H) {
                textField?.setFocused(true)
                return true
            }
            return false
        }
        companion object {
            fun visibleLen(s: String?): Int {
                if (s == null) return 0
                return s.replace(HEX_CODE_RE, "").replace(FORMAT_CODE_RE, "").length
            }
            private fun capWrapper(inner: (String) -> Unit, max: Int): (String) -> Unit {
                return { v ->
                    var s = v
                    while (s.isNotEmpty() && visibleLen(s) > max) s = s.substring(0, s.length - 1)
                    inner(s)
                }
            }
        }
    }

    open class ColorPickerSetting(name: String, desc: String, val getter: () -> Int, val setter: (Int) -> Unit, val defaultColor: Int? = null) : Setting(name, desc) {
        constructor(name: String, desc: String, prop: KMutableProperty0<Int>) : this(name, desc, { prop.get() }, { prop.set(it) }, defaultOf(prop))

        private fun presetCount(): Int = PRESET_ARGB.size + (if (defaultColor != null) 1 else 0)

        private val expandAnim = Easing.Anim(200)
        private var expanded = false
        private var pillX = 0
        private var pillW = 0
        private var activeTab = 0
        var hexField: EditBox? = null

        private fun indexOfCurrent(): Int {
            val cur = getter() or 0xFF000000.toInt()
            var best = 0
            var bestDist = Int.MAX_VALUE
            for (i in PRESET_ARGB.indices) {
                val dr = ((PRESET_ARGB[i] shr 16) and 0xFF) - ((cur shr 16) and 0xFF)
                val dg = ((PRESET_ARGB[i] shr 8) and 0xFF) - ((cur shr 8) and 0xFF)
                val db = (PRESET_ARGB[i] and 0xFF) - (cur and 0xFF)
                val dist = dr * dr + dg * dg + db * db
                if (dist < bestDist) { bestDist = dist; best = i }
            }
            return best
        }

        private fun initHexField(tr: Font) {
            if (hexField == null) {
                val tf = EditBox(tr, 0, 0, INPUT_W, INPUT_H, Component.empty())
                tf.setMaxLength(7)
                tf.value = ""
                hexField = tf
            }
        }

        private fun parseHex(s: String): Int? {
            val h = s.trim().removePrefix("#")
            if (h.length != 6 || h.any { !it.isDigit() && it.lowercaseChar() !in 'a'..'f' }) return null
            return try { (0xFF shl 24) or (h.toLong(16).toInt() and 0xFFFFFF) } catch (e: NumberFormatException) { FishDiag.fail("KittyMenuScreen.33", "validated hex '$h' failed to parse", e); null }
        }

        private fun commitHex() {
            val tf = hexField ?: return
            val argb = parseHex(tf.value) ?: return
            UserColorStore.add(argb)
            setter(argb)
            tf.value = ""
        }

        private fun contentHeight(): Int {
            return if (activeTab == 0) TAB_BAR_H + presetCount() * OPTION_H
            else TAB_BAR_H + HEX_ROW_H + Math.max(UserColorStore.all().size, 1) * OPTION_H
        }

        override fun getHeight(): Int {
            return ITEM_HEIGHT + Math.round(contentHeight() * expandAnim.progress())
        }

        override fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, sy: Int, mx: Int, my: Int, tr: Font) {
            st(ctx, tr, name, leftX, sy + (ITEM_HEIGHT - 8) / 2, TEXT_COLOR)
            val cur = getter() or 0xFF000000.toInt()
            val idx = PRESET_ARGB.indexOf(cur)
            val label = if (idx >= 0) PRESET_NAMES[idx] else "#" + Integer.toHexString(cur and 0xFFFFFF).padStart(6, '0').uppercase()
            val textW = stw(tr, label)
            val swatchD = 8
            pillW = textW + swatchD + 26
            pillX = rightX - pillW - 2
            val by = sy + (ITEM_HEIGHT - PILL_H) / 2
            val hov = mx >= pillX && mx <= pillX + pillW && my >= by && my <= by + PILL_H
            roundedRectRing(ctx, pillX, by, pillW, PILL_H, PILL_H / 2, 2, TRACK_OFF, if (hov) ACCENT_HOVER else ACCENT)
            disc(ctx, pillX + 12, by + PILL_H / 2, swatchD / 2, getter() or 0xFF000000.toInt())
            st(ctx, tr, label, pillX + 22, by + (PILL_H - 8) / 2 - 1, TEXT_COLOR)

            val animating = expandAnim.isAnimating()
            if (expanded || animating) {
                val oy = sy + ITEM_HEIGHT
                val innerX0 = leftX + 2
                val innerX1 = rightX - 2
                val ch = contentHeight()
                roundedRect(ctx, innerX0, oy, innerX1 - innerX0, ch, 5, SUBROW_BG)

                val tabW = (innerX1 - innerX0) / 2
                val tab0Hov = mx >= innerX0 && mx < innerX0 + tabW && my >= oy && my <= oy + TAB_BAR_H
                val tab1Hov = mx >= innerX0 + tabW && mx <= innerX1 && my >= oy && my <= oy + TAB_BAR_H
                st(ctx, tr, "Presets", innerX0 + (tabW - stw(tr, "Presets")) / 2, oy + (TAB_BAR_H - 8) / 2,
                    if (activeTab == 0) ACCENT_HOVER else (if (tab0Hov) TEXT_COLOR else SUBTEXT_COLOR))
                st(ctx, tr, "Your Colors", innerX0 + tabW + (tabW - stw(tr, "Your Colors")) / 2, oy + (TAB_BAR_H - 8) / 2,
                    if (activeTab == 1) ACCENT_HOVER else (if (tab1Hov) TEXT_COLOR else SUBTEXT_COLOR))
                val underlineX = if (activeTab == 0) innerX0 else innerX0 + tabW
                UiRecorder.fillRect(underlineX.toFloat(), (oy + TAB_BAR_H - 2).toFloat(), tabW.toFloat(), 2f, ACCENT)

                var cy = oy + TAB_BAR_H
                if (activeTab == 0) {
                    if (defaultColor != null) {
                        val dc = defaultColor or 0xFF000000.toInt()
                        val selected = cur == dc
                        val rowHov = mx >= innerX0 && mx <= innerX1 && my >= cy && my <= cy + OPTION_H
                        if (rowHov) roundedRect(ctx, innerX0 + 2, cy + 1, innerX1 - innerX0 - 4, OPTION_H - 2, 4, ROW_HOVER)
                        disc(ctx, innerX0 + 10, cy + OPTION_H / 2, 4, dc)
                        st(ctx, tr, "Default", innerX0 + 20, cy + (OPTION_H - 8) / 2,
                            if (selected) ACCENT_HOVER else (if (rowHov) TEXT_COLOR else SUBTEXT_COLOR))
                        if (selected) UiRecorder.fillRect(innerX0.toFloat(), (cy + 3).toFloat(), 2f, (OPTION_H - 6).toFloat(), ACCENT)
                        cy += OPTION_H
                    }
                    for (i in PRESET_ARGB.indices) {
                        val rowY = cy + i * OPTION_H
                        val selected = i == idx && (defaultColor == null || cur != (defaultColor or 0xFF000000.toInt()))
                        val rowHov = mx >= innerX0 && mx <= innerX1 && my >= rowY && my <= rowY + OPTION_H
                        if (rowHov) roundedRect(ctx, innerX0 + 2, rowY + 1, innerX1 - innerX0 - 4, OPTION_H - 2, 4, ROW_HOVER)
                        disc(ctx, innerX0 + 10, rowY + OPTION_H / 2, 4, PRESET_ARGB[i])
                        st(ctx, tr, PRESET_NAMES[i], innerX0 + 20, rowY + (OPTION_H - 8) / 2,
                            if (selected) ACCENT_HOVER else (if (rowHov) TEXT_COLOR else SUBTEXT_COLOR))
                        if (selected) UiRecorder.fillRect(innerX0.toFloat(), (rowY + 3).toFloat(), 2f, (OPTION_H - 6).toFloat(), ACCENT)
                    }
                } else {
                    initHexField(tr)
                    val fieldW = innerX1 - innerX0 - 4 - ADD_BTN_W - 4
                    val fieldX = innerX0 + 2
                    val fieldY = cy + (HEX_ROW_H - INPUT_H) / 2
                    nvgTextField(hexField!!, fieldX, fieldY, fieldW, INPUT_H)
                    val addX = fieldX + fieldW + 4
                    val addHov = mx >= addX && mx <= addX + ADD_BTN_W && my >= fieldY - 2 && my <= fieldY + INPUT_H + 2
                    roundedRect(ctx, addX, fieldY - 2, ADD_BTN_W, INPUT_H + 4, 3, if (addHov) ACCENT_HOVER else ACCENT)
                    st(ctx, tr, "Add", addX + (ADD_BTN_W - stw(tr, "Add")) / 2, fieldY + (INPUT_H - 8) / 2, -0x1)

                    cy += HEX_ROW_H
                    val colors = UserColorStore.all()
                    if (colors.isEmpty()) {
                        st(ctx, tr, "No custom colors yet - type a hex code above", innerX0 + 4, cy + (OPTION_H - 8) / 2, SUBTEXT_COLOR)
                    }
                    for (i in colors.indices) {
                        val rowY = cy + i * OPTION_H
                        val c = colors[i]
                        val selected = (getter() or 0xFF000000.toInt()) == c
                        val rowHov = mx >= innerX0 && mx <= innerX1 && my >= rowY && my <= rowY + OPTION_H
                        if (rowHov) roundedRect(ctx, innerX0 + 2, rowY + 1, innerX1 - innerX0 - 4, OPTION_H - 2, 4, ROW_HOVER)
                        disc(ctx, innerX0 + 10, rowY + OPTION_H / 2, 4, c)
                        st(ctx, tr, "#" + Integer.toHexString(c and 0xFFFFFF).padStart(6, '0').uppercase(), innerX0 + 20, rowY + (OPTION_H - 8) / 2,
                            if (selected) ACCENT_HOVER else (if (rowHov) TEXT_COLOR else SUBTEXT_COLOR))
                        if (selected) UiRecorder.fillRect(innerX0.toFloat(), (rowY + 3).toFloat(), 2f, (OPTION_H - 6).toFloat(), ACCENT)
                    }
                }
            }
        }

        override fun onClick(mx: Int, my: Int, leftX: Int, rightX: Int, sy: Int, btn: Int): Boolean {
            val by = sy + (ITEM_HEIGHT - PILL_H) / 2
            if (mx >= pillX && mx <= pillX + pillW && my >= by && my <= by + PILL_H) {
                if (btn == 1) {
                    setter(PRESET_ARGB[(indexOfCurrent() + 1) % PRESET_ARGB.size])
                } else {
                    expanded = !expanded
                    expandAnim.setTarget(expanded)
                }
                return true
            }
            if (!expanded) return false

            val oy = sy + ITEM_HEIGHT
            val innerX0 = leftX + 2
            val innerX1 = rightX - 2
            val tabW = (innerX1 - innerX0) / 2

            if (my >= oy && my <= oy + TAB_BAR_H) {
                if (mx >= innerX0 && mx < innerX0 + tabW) { activeTab = 0; return true }
                if (mx >= innerX0 + tabW && mx <= innerX1) { activeTab = 1; return true }
                return true
            }

            var cy = oy + TAB_BAR_H
            if (activeTab == 0) {
                if (defaultColor != null) {
                    if (mx >= innerX0 && mx <= innerX1 && my >= cy && my <= cy + OPTION_H) {
                        setter(defaultColor)
                        expanded = false
                        expandAnim.setTarget(false)
                        return true
                    }
                    cy += OPTION_H
                }
                for (i in PRESET_ARGB.indices) {
                    val rowY = cy + i * OPTION_H
                    if (mx >= innerX0 && mx <= innerX1 && my >= rowY && my <= rowY + OPTION_H) {
                        setter(PRESET_ARGB[i])
                        expanded = false
                        expandAnim.setTarget(false)
                        return true
                    }
                }
            } else {
                val fieldW = innerX1 - innerX0 - 4 - ADD_BTN_W - 4
                val fieldX = innerX0 + 2
                val fieldY = cy + (HEX_ROW_H - INPUT_H) / 2
                if (mx >= fieldX && mx <= fieldX + fieldW && my >= fieldY && my <= fieldY + INPUT_H) {
                    hexField?.let { tf ->
                        tf.setFocused(true)
                        val len = tf.value.length
                        tf.cursorPosition = len; tf.setHighlightPos(len)
                    }
                    return true
                }
                val addX = fieldX + fieldW + 4
                if (mx >= addX && mx <= addX + ADD_BTN_W && my >= fieldY - 2 && my <= fieldY + INPUT_H + 2) {
                    commitHex()
                    return true
                }
                cy += HEX_ROW_H
                val colors = UserColorStore.all()
                for (i in colors.indices) {
                    val rowY = cy + i * OPTION_H
                    if (mx >= innerX0 && mx <= innerX1 && my >= rowY && my <= rowY + OPTION_H) {
                        setter(colors[i])
                        expanded = false
                        expandAnim.setTarget(false)
                        return true
                    }
                }
            }
            return false
        }

        companion object {
            val PRESET_ARGB: IntArray = intArrayOf(
                0xFFFFFFFF.toInt(), 0xFFFF5555.toInt(), 0xFFAA0000.toInt(), 0xFFFFAA00.toInt(), 0xFFFFFF55.toInt(),
                0xFF55FF55.toInt(), 0xFF00AA00.toInt(), 0xFF55FFFF.toInt(), 0xFF00AAAA.toInt(), 0xFF5555FF.toInt(),
                0xFF0000AA.toInt(), 0xFFAA00AA.toInt(), 0xFFFF55FF.toInt(), 0xFF663311.toInt(), 0xFFAAAAAA.toInt(),
                0xFF555555.toInt(), 0xFF000000.toInt()
            )
            val PRESET_NAMES: Array<String> = arrayOf(
                "White", "Red", "Dark Red", "Orange", "Yellow",
                "Green", "Dark Green", "Aqua", "Dark Aqua", "Blue",
                "Dark Blue", "Purple", "Pink", "Brown", "Gray",
                "Dark Gray", "Black"
            )
            private const val TAB_BAR_H = 18

            fun defaultOf(prop: KMutableProperty0<Int>): Int? {
                val owner = ((prop as? kotlin.jvm.internal.CallableReference)?.owner as? kotlin.jvm.internal.ClassBasedDeclarationContainer)?.jClass
                    ?: return ColorDefaults.of(prop.name)
                val cls = if (owner.simpleName == "Companion") owner.enclosingClass ?: owner else owner
                return ColorDefaults.of(cls, prop.name) ?: ColorDefaults.of(prop.name)
            }
            private const val HEX_ROW_H = 22
            private const val ADD_BTN_W = 32
        }
    }

    class ConditionalColorPickerSetting(
        name: String, desc: String, val visible: () -> Boolean,
        getter: () -> Int, setter: (Int) -> Unit, defaultColor: Int? = null
    ) : ColorPickerSetting(name, desc, getter, setter, defaultColor) {
        val shownName: String = name

        private fun syncName() { this.name = if (visible()) shownName else "" }

        override fun getHeight(): Int {
            syncName()
            if (!visible()) return 0
            return super.getHeight()
        }
        override fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, sy: Int, mx: Int, my: Int, tr: Font) {
            syncName()
            if (!visible()) return
            super.render(ctx, leftX, rightX, sy, mx, my, tr)
        }
        override fun onClick(mx: Int, my: Int, leftX: Int, rightX: Int, sy: Int, btn: Int): Boolean {
            syncName()
            if (!visible()) return false
            return super.onClick(mx, my, leftX, rightX, sy, btn)
        }
    }

    class ButtonSetting(name: String, desc: String, val label: () -> String, val action: Runnable) : Setting(name, desc) {
        constructor(name: String, desc: String, label: String, action: Runnable) : this(name, desc, { label }, action)
        constructor(name: String, desc: String, action: Runnable) : this(name, desc, { "Open" }, action)

        private fun buttonWidth(tr: Font, text: String): Int = stw(tr, text) + 24

        override fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, sy: Int, mx: Int, my: Int, tr: Font) {
            val text = label()
            val bw = buttonWidth(tr, text)
            val bx = rightX - bw - 2
            val by = sy + (ITEM_HEIGHT - PILL_H) / 2
            val hov = mx >= bx && mx <= bx + bw && my >= by && my <= by + PILL_H
            roundedRect(ctx, bx, by, bw, PILL_H, PILL_H / 2, if (hov) ACCENT_HOVER else ACCENT)
            st(ctx, tr, text, bx + (bw - stw(tr, text)) / 2, by + (PILL_H - 8) / 2 - 1, -0x1)
        }
        override fun onClick(mx: Int, my: Int, leftX: Int, rightX: Int, sy: Int, btn: Int): Boolean {
            val tr = Minecraft.getInstance().font ?: return false
            val bw = buttonWidth(tr, label())
            val bx = rightX - bw - 2
            val by = sy + (ITEM_HEIGHT - PILL_H) / 2
            if (mx >= bx && mx <= bx + bw && my >= by && my <= by + PILL_H) {
                action.run(); return true
            }
            return false
        }
    }

    class KeybindSetting(name: String, desc: String, val getter: () -> KeyMapping?) : Setting(name, desc) {
        var capturing = false
        private var pillX = 0
        private var pillW = 0
        private fun label(): String {
            if (capturing) return "..."
            val kb = getter() ?: return "-"
            return if (kb.isUnbound) "Not Bound" else kb.translatedKeyMessage.string
        }
        override fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, sy: Int, mx: Int, my: Int, tr: Font) {
            val t = label()
            val textW = stw(tr, t)
            pillW = textW + 20
            pillX = rightX - pillW - 2
            val by = sy + (ITEM_HEIGHT - PILL_H) / 2
            val hov = mx >= pillX && mx <= pillX + pillW && my >= by && my <= by + PILL_H
            val ring = if (capturing) ACCENT_HOVER else (if (hov) ACCENT else 0xFF464C56.toInt())
            roundedRectRing(ctx, pillX, by, pillW, PILL_H, PILL_H / 2, 2, TRACK_OFF, ring)
            st(ctx, tr, t, pillX + (pillW - textW) / 2, by + (PILL_H - 8) / 2 - 1, if (capturing) ACCENT_HOVER else TEXT_COLOR)
        }
        override fun onClick(mx: Int, my: Int, leftX: Int, rightX: Int, sy: Int, btn: Int): Boolean {
            val by = sy + (ITEM_HEIGHT - PILL_H) / 2
            if (mx >= pillX && mx <= pillX + pillW && my >= by && my <= by + PILL_H) {
                capturing = true; return true
            }
            return false
        }
        fun applyKey(key: InputConstants.Key) {
            val kb = getter() ?: return
            kb.setKey(key)
            KeyMapping.resetMapping()
            try { Minecraft.getInstance().options.save() } catch (t: Throwable) { FishDiag.fail("KittyMenuScreen.35", "options save after binding '$name' failed", t) }
            capturing = false
        }
    }

    class InputIntSetting(name: String, desc: String, val getter: () -> Int, val setter: (Int) -> Unit) : Setting(name, desc) {
        constructor(name: String, desc: String, prop: KMutableProperty0<Int>) : this(name, desc, { prop.get() }, { prop.set(it) })

        var textField: EditBox? = null
        fun initField(tr: Font) {
            if (textField == null) {
                val tf = EditBox(tr, 0, 0, INPUT_W, INPUT_H, Component.empty())
                tf.setMaxLength(10)
                tf.value = getter().toString()
                tf.setResponder { s ->
                    try { setter(Integer.parseInt(s.trim())) }
                    catch (ignored: NumberFormatException) {}
                }
                textField = tf
            }
        }
        override fun getHeight(): Int = TWO_LINE_H
        override fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, sy: Int, mx: Int, my: Int, tr: Font) {
            st(ctx, tr, name, leftX + 2, sy + 2, TEXT_COLOR)
            initField(tr)
            val ix = leftX + 2
            val iy = sy + TWO_LINE_CTRL_Y
            nvgTextField(textField!!, ix, iy, INPUT_W, INPUT_H)
        }
        override fun onClick(mx: Int, my: Int, leftX: Int, rightX: Int, sy: Int, btn: Int): Boolean {
            val ix = leftX + 2
            val iy = sy + TWO_LINE_CTRL_Y
            if (mx >= ix && mx <= ix + INPUT_W && my >= iy && my <= iy + INPUT_H) {
                textField?.setFocused(true)
                return true
            }
            return false
        }
    }

    class InputDoubleSetting(name: String, desc: String, val getter: () -> Double, val setter: (Double) -> Unit) : Setting(name, desc) {
        constructor(name: String, desc: String, prop: KMutableProperty0<Double>) : this(name, desc, { prop.get() }, { prop.set(it) })

        var textField: EditBox? = null
        fun initField(tr: Font) {
            if (textField == null) {
                val tf = EditBox(tr, 0, 0, INPUT_W, INPUT_H, Component.empty())
                tf.setMaxLength(12)
                tf.value = getter().toString()
                tf.setResponder { s ->
                    try { setter(java.lang.Double.parseDouble(s.trim())) }
                    catch (ignored: NumberFormatException) {}
                }
                textField = tf
            }
        }
        override fun getHeight(): Int = TWO_LINE_H
        override fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, sy: Int, mx: Int, my: Int, tr: Font) {
            st(ctx, tr, name, leftX + 2, sy + 2, TEXT_COLOR)
            initField(tr)
            val ix = leftX + 2
            val iy = sy + TWO_LINE_CTRL_Y
            nvgTextField(textField!!, ix, iy, INPUT_W, INPUT_H)
        }
        override fun onClick(mx: Int, my: Int, leftX: Int, rightX: Int, sy: Int, btn: Int): Boolean {
            val ix = leftX + 2
            val iy = sy + TWO_LINE_CTRL_Y
            if (mx >= ix && mx <= ix + INPUT_W && my >= iy && my <= iy + INPUT_H) {
                textField?.setFocused(true)
                return true
            }
            return false
        }
    }

    class LabelSetting(name: String, desc: String) : Setting(name, desc) {
        override fun getHeight(): Int = if (description.isEmpty()) ITEM_HEIGHT else TWO_LINE_H
        override fun render(ctx: GuiGraphicsExtractor, leftX: Int, rightX: Int, sy: Int, mx: Int, my: Int, tr: Font) {
            val w = rightX - leftX - 4
            st(ctx, tr, fit(name, w), leftX + 2, sy + 2, TEXT_COLOR)
            if (description.isNotEmpty()) st(ctx, tr, fit(description, w), leftX + 2, sy + 12, SUBTEXT_COLOR)
        }
    }

    companion object {
        private var ACCENT: Int = ScreenTheme.ACCENT
        private var ACCENT_HOVER: Int = ScreenTheme.ACCENT_HOVER
        private const val DIM_TOP = 0x2E000000
        private const val DIM_BOT = 0x50000000
        private const val ROW_HOVER = 0x1EFFFFFF
        private var ROW_ENABLED: Int = 0x2624B6B0
        private var ROW_BUTTON: Int = 0xFF1E2227.toInt()
        private const val ROW_RADIUS = 3f
        private val SUBROW_BG = 0xFF0F1317.toInt()
        private val TRACK_OFF = 0xFF3A3F48.toInt()
        private val TEXT_COLOR = ScreenTheme.TEXT_COLOR
        private val SUBTEXT_COLOR = ScreenTheme.SUBTEXT_COLOR
        private val HINT_COLOR = 0xFFFFFFFF.toInt()
        private val CHEVRON_COLOR = 0xFF6C7885.toInt()

        private const val TEXT_SCALE = ScreenTheme.TEXT_SCALE

        private const val MARGIN = 16
        private const val TOP_BAR_H = 26
        private const val BOTTOM_RESERVE = 46

        private const val COLUMN_GUTTER = 6
        private const val CARD_RADIUS = 7
        private const val HEADER_H = 36
        private val COLUMN_SUBTITLES = mapOf(
            "Drops" to "Rare drop alerts & tracking",
            "Dungeons" to "Chests, loot & profit",
            "Farming" to "Garden farming tools",
            "Slayer" to "Slayer boss helpers",
            "Fishing" to "Sea creatures & trophy fish",
            "Render" to "Hats, halos & cosmetics",
            "World" to "Sky, light, weather & time",
            "HUD" to "On-screen elements",
            "Client" to "Menu, kitty & extras",
            "Mining" to "Mines, Hollows & Glacite",
            "Rift" to "Rift dimension helpers",
            "Kuudra" to "Crimson Isle boss run tools",
            "Diana" to "Mythological event tools",
            "Garden" to "Garden farming tools",
        )
        private const val HEADER_STRIP_H = 3
        private const val MIN_COLUMN_W = 172
        private const val MAX_COLUMN_W = 260
        private const val STACK_W = 176
        private const val STACK_TAB_H = 24
        private const val STACK_SUB_INDENT = 10
        private const val DRAG_THRESHOLD = 4

        private const val ROW_H = 22
        private const val ROW_GAP = 3
        private const val ITEM_HEIGHT = 22
        private const val PILL_H = 18
        private const val OPTION_H = 16
        private val SLIDER_BG = 0xFF2C3138.toInt()
        private val SLIDER_FILL = ACCENT
        private const val SLIDER_W = 56
        private const val SLIDER_H = 5
        private const val INPUT_W = 62
        private const val INPUT_H = 14
        private const val SUBCAT_HEIGHT = 13
        private const val SUBCAT_HEIGHT_2 = 22
        private const val TWO_LINE_H = 36
        private const val SLIDER_ROW_H = 24
        private const val SLIDER_CTRL_Y = 13
        private const val TWO_LINE_CTRL_Y = 20

        private const val NVG_BASE_TEXT_SIZE = 9.5f
        private const val INPUT_TEXT_SIZE = 7f

        private const val SUBCAT_TEXT_SIZE = NVG_BASE_TEXT_SIZE * 1.15f

        fun roundedRect(ctx: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, r: Int, color: Int) {
            UiRecorder.fillRoundedRect(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat(), r.toFloat(), color)
        }

        fun roundRect(ctx: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int, r: Int, color: Int) {
            roundedRect(ctx, x1, y1, x2 - x1, y2 - y1, r, color)
        }

        fun roundedRectRing(ctx: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, r: Int, strokeW: Int, fillColor: Int, ringColor: Int) {
            UiRecorder.roundedRectRing(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat(), r.toFloat(), strokeW.toFloat(), fillColor, ringColor)
        }

        fun pill(ctx: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int, color: Int) {
            val h = y2 - y1
            roundedRect(ctx, x1, y1, x2 - x1, h, h / 2, color)
        }

        fun disc(ctx: GuiGraphicsExtractor, cx: Int, cy: Int, r: Int, color: Int) {
            UiRecorder.disc(cx.toFloat(), cy.toFloat(), r.toFloat(), color)
        }

        private fun nf(x1: Int, y1: Int, x2: Int, y2: Int, color: Int) {
            UiRecorder.fillRect(x1.toFloat(), y1.toFloat(), (x2 - x1).toFloat(), (y2 - y1).toFloat(), color)
        }

        fun st(ctx: GuiGraphicsExtractor, tr: Font, s: String, x: Int, y: Int, color: Int) {
            UiRecorder.text(s, x.toFloat(), y.toFloat(), NVG_BASE_TEXT_SIZE * TEXT_SCALE, color)
        }
        fun stw(tr: Font, s: String): Int = Math.ceil(UiRecorder.textWidth(s, NVG_BASE_TEXT_SIZE * TEXT_SCALE).toDouble()).toInt()

        fun stBold(ctx: GuiGraphicsExtractor, tr: Font, s: String, x: Int, y: Int, color: Int) {
            UiRecorder.textBold(s, x.toFloat(), y.toFloat(), SUBCAT_TEXT_SIZE * TEXT_SCALE, color)
        }

        fun sst(ctx: GuiGraphicsExtractor, tr: Font, s: String, x: Int, y: Int, color: Int, scale: Float) {
            UiRecorder.text(s, x.toFloat(), y.toFloat(), NVG_BASE_TEXT_SIZE * scale, color)
        }
        fun sw(tr: Font, s: String, scale: Float): Int = Math.ceil(UiRecorder.textWidth(s, NVG_BASE_TEXT_SIZE * scale).toDouble()).toInt()

        fun drawChevron(ctx: GuiGraphicsExtractor, gx: Int, cy: Int, open: Boolean, color: Int) {
            UiRecorder.chevron(gx.toFloat(), cy.toFloat(), open, color)
        }

        fun nvgTextField(tf: EditBox, x: Int, y: Int, w: Int, h: Int) {
            val focused = tf.isFocused
            UiRecorder.roundedRectRing(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat(), 3f, 1f, SUBROW_BG, if (focused) ACCENT else TRACK_OFF)
            nvgTextFieldContent(tf, x, y, w, h)
        }

        fun nvgTextFieldContent(tf: EditBox, x: Int, y: Int, w: Int, h: Int) {
            val text = tf.value
            val cursor = Math.min(tf.cursorPosition, text.length)
            val cursorX = UiRecorder.textWidth(text.substring(0, cursor), INPUT_TEXT_SIZE)
            val pad = 3f
            val visibleW = w - pad * 2f
            val scroll = Math.max(0f, cursorX - visibleW)
            UiRecorder.pushScissor((x + 1).toFloat(), (y + 1).toFloat(), (w - 2).toFloat(), (h - 2).toFloat())
            UiRecorder.text(text, x + pad - scroll, y + (h - INPUT_TEXT_SIZE) / 2f, INPUT_TEXT_SIZE, TEXT_COLOR)
            if (tf.isFocused && (System.currentTimeMillis() / 500) % 2 == 0L) {
                UiRecorder.fillRect(x + pad + cursorX - scroll, (y + 2).toFloat(), 1f, (h - 4).toFloat(), TEXT_COLOR)
            }
            UiRecorder.popScissor()
        }

        /** The KittyAddon module's description, shown under its name. */
        private fun descFor(name: String): String =
            Modules.ALL.firstOrNull { it.name() == name }?.description() ?: com.exkor.kittyaddon.fm.Features.describe(name) ?: if (name == "UI Customization") "Colors, animations and size of this menu" else ""

        private fun makeButtonInput(name: String, prop: KMutableProperty0<String>): InputSetting {
            val s = InputSetting(name, "", prop)
            s.hint = "command without /"
            return s
        }

        fun drawTogglePill(ctx: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, on: Boolean, knobProgress: Float, hover: Boolean) {
            val track = if (on) (if (hover) ACCENT_HOVER else ACCENT) else TRACK_OFF
            val ring = if (on) (if (hover) ACCENT_HOVER else ACCENT) else (if (hover) 0xFF565C68.toInt() else 0xFF464C56.toInt())
            roundedRectRing(ctx, x, y, w, h, h / 2, 2, track, ring)
            val knobR = h / 2 - 3
            val knobX = x + knobR + 3 + Math.round(knobProgress * (w - 2 * (knobR + 3)))
            disc(ctx, knobX, y + h / 2, knobR, 0xFFFFFFFF.toInt())
        }
    }
}
