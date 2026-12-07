package com.exkor.kittyaddon.menu

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import kotlin.math.max
import kotlin.math.min

/**
 * Base for KittyAddon's popup screens drawn as one panel: the game draws items, models and panel backgrounds (so items
 * show on them), the vector layer draws text and widgets on top. Widgets are immediate mode: drawn each frame, with the
 * clickable areas collected while drawing.
 */
abstract class KittyUiScreen(title: String, protected val parent: Screen?) : Screen(Component.literal(title)), HasUiOverlay {

    companion object {
        val ACCENT = ScreenTheme.ACCENT
        val TEXT = ScreenTheme.TEXT_COLOR
        val SUB = ScreenTheme.SUBTEXT_COLOR
        val CARD_BG = ScreenTheme.CARD_BG
        val BG_PANEL = 0xF20E1016.toInt()
        val BG_SECTION = 0xFF171A22.toInt()
        val BORDER = 0xFF2A2D38.toInt()
        val FIELD_BG = 0xFF1A1E26.toInt()
        val FIELD_BORDER = 0xFF2E333D.toInt()
        val INNER = 0xFF141821.toInt()
        val SLOT_BG = 0xFF1C2029.toInt()
        val ROW_HOVER = 0xFF1F232D.toInt()
        val BAD = 0xFFFF5555.toInt()
        val DIM = 0xFF5C6673.toInt()
        val DARK_TEXT = 0xFF06110F.toInt()
        const val HEADER_H = 44
        const val FOOTER_H = 32
    }

    private class Hit(val x: Int, val y: Int, val w: Int, val h: Int, val right: Boolean, val action: () -> Unit) {
        fun contains(mx: Int, my: Int) = mx >= x && mx < x + w && my >= y && my < y + h
    }

    /** Something that follows the mouse while the button is held, from a press inside its area. */
    protected class Drag(val x: Int, val y: Int, val w: Int, val h: Int, val onMove: (Int, Int) -> Unit, val onRelease: () -> Unit)

    protected var px = 0; protected var py = 0; protected var pw = 0; protected var ph = 0
    protected var vw = 0; protected var vh = 0
    protected var mx = 0; protected var my = 0
    protected var sc = 1f
    private val hits = ArrayList<Hit>()
    private val drags = ArrayList<Drag>()
    private var activeDrag: Drag? = null
    private val clips = ArrayList<IntArray>()
    protected var focused: EditBox? = null; private set
    private var tooltip: List<Component>? = null
    protected var closing = false

    /** Panel size wanted, before fitting it to the window. */
    protected abstract fun panelSize(): Pair<Int, Int>
    protected abstract fun draw(ctx: GuiGraphicsExtractor)
    protected open fun onDone() {}

    override fun init() {
        sc = UiScale.factor()
        vw = (width / sc).toInt(); vh = (height / sc).toInt()
        val (w, h) = panelSize()
        pw = min(w, vw - 16); ph = min(h, vh - 16)
        px = (vw - pw) / 2; py = max(8, (vh - ph) / 2)
    }

    override fun isPauseScreen(): Boolean = false
    override fun extractBackground(ctx: GuiGraphicsExtractor, mx: Int, my: Int, d: Float) {}
    override fun extractTransparentBackground(ctx: GuiGraphicsExtractor) {}
    override fun paintUiOverlay() = UiRenderer.paint(width, height, UiScale.factor())

    override fun extractRenderState(ctx: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        sc = UiScale.factor()
        mx = UiScale.vx(mouseX); my = UiScale.vx(mouseY)
        UiRecorder.clear()
        hits.clear(); drags.clear(); clips.clear(); tooltip = null
        ctx.pose().pushMatrix()
        ctx.pose().scale(sc, sc)
        ctx.fill(0, 0, vw + 1, vh + 1, 0x99000000.toInt())
        ScreenTheme.roundedRect(ctx, px, py, pw, ph, 10, BG_PANEL)
        UiRecorder.dropShadow(px.toFloat(), py.toFloat(), pw.toFloat(), ph.toFloat(), 10f, 16f, 0x70000000)
        UiRecorder.roundedRectRing(px.toFloat(), py.toFloat(), pw.toFloat(), ph.toFloat(), 10f, 1f, 0, BORDER)
        runCatching { draw(ctx) }.onFailure { MenuDiag.fail("KittyUi.1", "${title.string} draw failed", it) }
        ctx.pose().popMatrix()
        tooltip?.let { ScreenTheme.nItemTooltip(it, mx, my, vw, vh, 1f, sc) }
        super.extractRenderState(ctx, mouseX, mouseY, delta)
    }

    // ---- frame ----

    protected fun header(title: String, subtitle: String) {
        UiRecorder.fillRectTopRounded(px + 1f, py + 1f, pw - 2f, HEADER_H - 1f, 9f, BG_SECTION)
        rect(px, py + HEADER_H, pw, 1, BORDER)
        UiRecorder.textBold(title, px + 14f, py + 11f, 10f, TEXT)
        text(subtitle, px + 14f, py + 26f, 7f, SUB)
    }

    protected fun footerLine(): Int {
        val fy = py + ph - FOOTER_H
        rect(px, fy, pw, 1, BORDER)
        return fy
    }

    // ---- drawing ----

    protected fun text(s: String, x: Float, y: Float, size: Float, color: Int) = UiRecorder.text(s, x, y, size, color)
    protected fun bold(s: String, x: Float, y: Float, size: Float, color: Int) = UiRecorder.textBold(s, x, y, size, color)
    protected fun tw(s: String, size: Float): Float = UiRecorder.textWidth(s, size)
    protected fun rect(x: Int, y: Int, w: Int, h: Int, color: Int) = ScreenTheme.nRect(x, y, w, h, color)

    /** A sunken box drawn by the game, so items can sit on it. */
    protected fun box(ctx: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, color: Int = INNER, r: Int = 6) =
        ScreenTheme.roundedRect(ctx, x, y, w, h, r, color)

    protected fun tip(lines: List<Component>) { tooltip = lines }
    protected fun tip(s: String) { tooltip = listOf(Component.literal(s)) }

    protected fun clipped(x: Int, y: Int, w: Int, h: Int): IntArray? {
        var x0 = x; var y0 = y; var x1 = x + w; var y1 = y + h
        clips.lastOrNull()?.let { c -> x0 = max(x0, c[0]); y0 = max(y0, c[1]); x1 = min(x1, c[0] + c[2]); y1 = min(y1, c[1] + c[3]) }
        return if (x1 <= x0 || y1 <= y0) null else intArrayOf(x0, y0, x1 - x0, y1 - y0)
    }

    protected fun inside(x: Int, y: Int, w: Int, h: Int): Boolean {
        val c = clips.lastOrNull()
        if (c != null && (mx < c[0] || my < c[1] || mx >= c[0] + c[2] || my >= c[1] + c[3])) return false
        return mx >= x && mx < x + w && my >= y && my < y + h
    }

    protected fun hit(x: Int, y: Int, w: Int, h: Int, right: Boolean = false, action: () -> Unit) {
        val r = clipped(x, y, w, h) ?: return
        hits.add(Hit(r[0], r[1], r[2], r[3], right, action))
    }

    protected fun drag(x: Int, y: Int, w: Int, h: Int, onRelease: () -> Unit = {}, onMove: (Int, Int) -> Unit) {
        val r = clipped(x, y, w, h) ?: return
        drags.add(Drag(r[0], r[1], r[2], r[3], onMove, onRelease))
    }

    /** Clips both layers to a rectangle (the game's too, for items in scrolling lists). */
    protected fun pushClip(ctx: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int) {
        clips.add(intArrayOf(x, y, w, h))
        UiRecorder.pushScissor(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat())
        runCatching { ctx.enableScissor(x, y, x + w, y + h) }
    }

    protected fun popClip(ctx: GuiGraphicsExtractor) {
        clips.removeLastOrNull()
        UiRecorder.popScissor()
        runCatching { ctx.disableScissor() }
    }

    // ---- widgets ----

    protected fun field(v: String = "", maxLength: Int = 256, onChange: (String) -> Unit = {}) =
        EditBox(font, 0, 0, 100, 18, Component.literal("")).also {
            it.setMaxLength(maxLength); it.setBordered(false); it.setValue(v); it.setResponder(onChange)
        }

    /** Sets a field without telling its listener. */
    protected fun setQuietly(f: EditBox, v: String, listener: (String) -> Unit) {
        f.setResponder {}; f.value = v; f.setResponder(listener)
    }

    protected fun setFocus(f: EditBox?) {
        focused?.isFocused = false
        focused = f
        f?.isFocused = true
    }

    protected fun drawField(f: EditBox, x: Int, y: Int, w: Int, h: Int, placeholder: String, bad: Boolean = false) {
        val foc = focused === f
        ScreenTheme.nRoundedRectRing(x, y, w, h, 4, 1, FIELD_BG, if (bad) BAD else if (foc) ACCENT else FIELD_BORDER)
        if (f.value.isEmpty() && !foc) text(placeholder, x + 4f, y + (h - 7.5f) / 2f, 7.5f, DIM)
        else ScreenTheme.nTextFieldContent(f, foc, x, y, w, h, 7.5f)
        hit(x, y, w, h) { setFocus(f) }
    }

    protected fun button(label: String, x: Int, y: Int, w: Int, h: Int = 18, primary: Boolean = false, enabled: Boolean = true, action: () -> Unit) {
        val hov = enabled && inside(x, y, w, h)
        when {
            primary -> ScreenTheme.nRoundedRect(x, y, w, h, h / 2, if (hov) ScreenTheme.ACCENT_HOVER else ACCENT)
            else -> ScreenTheme.nRoundedRectRing(x, y, w, h, 5, 1, FIELD_BG, if (hov) ACCENT else FIELD_BORDER)
        }
        val size = 7.5f
        text(label, x + (w - tw(label, size)) / 2f, y + (h - size) / 2f, size, if (primary) DARK_TEXT else if (enabled) TEXT else DIM)
        if (enabled) hit(x, y, w, h, action = action)
    }

    protected fun chip(label: String, x: Int, y: Int, on: Boolean, h: Int = 14, action: () -> Unit): Int {
        val w = tw(label, 7f).toInt() + 12
        val hov = inside(x, y, w, h)
        if (on) ScreenTheme.nRoundedRect(x, y, w, h, 4, ACCENT)
        else ScreenTheme.nRoundedRectRing(x, y, w, h, 4, 1, if (hov) ROW_HOVER else CARD_BG, if (hov) ACCENT else FIELD_BORDER)
        text(label, x + 6f, y + (h - 7f) / 2f, 7f, if (on) DARK_TEXT else if (hov) TEXT else SUB)
        hit(x, y, w, h, action = action)
        return w
    }

    /** A checkbox with its label; returns its width. */
    protected fun checkbox(label: String, on: Boolean, x: Int, y: Int, flip: () -> Unit): Int {
        if (on) UiRecorder.fillRoundedRect(x.toFloat(), y.toFloat(), 10f, 10f, 3f, ACCENT)
        else UiRecorder.roundedRectRing(x.toFloat(), y.toFloat(), 10f, 10f, 3f, 1f, FIELD_BG, FIELD_BORDER)
        if (on) bold("✓", x + 5 - tw("✓", 6.5f) / 2f, y + 1.5f, 6.5f, DARK_TEXT)
        val w = 15 + tw(label, 7f).toInt()
        text(label, x + 15f, y + 1.5f, 7f, if (inside(x, y - 2, w, 14)) TEXT else SUB)
        hit(x, y - 2, w, 14, action = flip)
        return w
    }

    /** A labelled slider over [lo, hi], snapped to [step]. */
    protected fun slider(label: String, value: Float, lo: Float, hi: Float, step: Float, x: Int, y: Int, w: Int, onChange: (Float) -> Unit) {
        text(label, x.toFloat(), y.toFloat(), 7f, SUB)
        val ty = y + 11
        val f = ((value - lo) / (hi - lo)).coerceIn(0f, 1f)
        UiRecorder.fillRoundedRect(x.toFloat(), ty + 2f, w.toFloat(), 4f, 2f, FIELD_BORDER)
        UiRecorder.fillRoundedRect(x.toFloat(), ty + 2f, w * f, 4f, 2f, ACCENT)
        UiRecorder.disc(x + w * f, ty + 4f, 4.5f, if (inside(x - 4, ty - 3, w + 8, 14)) ScreenTheme.ACCENT_HOVER else ACCENT)
        drag(x - 4, ty - 3, w + 8, 14) { dx, _ ->
            val raw = lo + ((dx - x).toFloat() / w).coerceIn(0f, 1f) * (hi - lo)
            onChange((Math.round(raw / step) * step).coerceIn(lo, hi))
        }
    }

    protected fun hexOf(c: Int) = "#" + Integer.toHexString(c and 0xFFFFFF).padStart(6, '0').uppercase()

    protected fun parseHex(s: String): Int? {
        val h = s.trim().removePrefix("#")
        if (h.length != 6 || h.any { !it.isDigit() && it.lowercaseChar() !in 'a'..'f' }) return null
        return h.toInt(16)
    }

    /** An HSB colour picker: a saturation/brightness square twice as wide as tall, a hue bar and a hex box. */
    protected inner class Picker(var get: () -> Int, var set: (Int, Boolean) -> Unit) {
        var hue = 0f; var sat = 1f; var bri = 1f
        private var seen: Int? = null
        private val typed: (String) -> Unit = { s -> parseHex(s)?.let { c -> seen = c; fromRgb(c); set(c, true) } }
        val hex = field("", 7, typed)

        fun sync() {
            val c = get() and 0xFFFFFF
            if (c == seen) return
            seen = c
            fromRgb(c)
            if (focused !== hex) setQuietly(hex, hexOf(c), typed)
        }

        private fun fromRgb(c: Int) {
            val hsb = java.awt.Color.RGBtoHSB((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF, null)
            if (hsb[1] > 0f && hsb[2] > 0f) hue = hsb[0]
            sat = hsb[1]; bri = hsb[2]
        }

        private fun apply(release: Boolean) {
            val c = java.awt.Color.HSBtoRGB(hue, sat, bri) and 0xFFFFFF
            seen = c
            if (focused !== hex) setQuietly(hex, hexOf(c), typed)
            set(c, release)
        }

        /** The square and hue bar; returns the height used. */
        fun drawSquare(x: Int, y: Int, h: Int): Int {
            sync()
            val w = h * 2
            val pure = java.awt.Color.HSBtoRGB(hue, 1f, 1f) or 0xFF000000.toInt()
            UiRecorder.fillRectHGradient(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat(), -1, pure)
            UiRecorder.fillRectVGradient(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat(), 0, 0xFF000000.toInt())
            UiRecorder.roundedRectRing(x + sat * w - 3f, y + (1 - bri) * h - 3f, 6f, 6f, 3f, 1.5f, 0, -1)
            drag(x, y, w, h, { apply(true) }) { dx, dy ->
                sat = ((dx - x).toFloat() / w).coerceIn(0f, 1f)
                bri = 1f - ((dy - y).toFloat() / h).coerceIn(0f, 1f)
                apply(false)
            }
            val by = y + h + 4
            val seg = w / 6f
            for (i in 0 until 6) UiRecorder.fillRectHGradient(x + i * seg, by.toFloat(), seg + 0.5f, 7f,
                java.awt.Color.HSBtoRGB(i / 6f, 1f, 1f) or 0xFF000000.toInt(), java.awt.Color.HSBtoRGB((i + 1) / 6f, 1f, 1f) or 0xFF000000.toInt())
            UiRecorder.roundedRectRing(x + hue * w - 2f, by - 1f, 4f, 9f, 2f, 1.5f, 0, -1)
            drag(x, by - 1, w, 9, { apply(true) }) { dx, _ -> hue = ((dx - x).toFloat() / w).coerceIn(0f, 0.999f); apply(false) }
            return h + 11
        }

        fun drawHex(x: Int, y: Int, w: Int) {
            UiRecorder.fillRoundedRect(x.toFloat(), y.toFloat(), 16f, 16f, 4f, get() or 0xFF000000.toInt())
            drawField(hex, x + 20, y, w - 20, 16, "#RRGGBB", parseHex(hex.value) == null)
        }
    }

    // ---- input ----

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        val x = UiScale.vx(click.x()); val y = UiScale.vx(click.y())
        val right = click.button() == InputConstants.MOUSE_BUTTON_RIGHT
        if (!right) drags.lastOrNull { x >= it.x && x < it.x + it.w && y >= it.y && y < it.y + it.h }?.let {
            setFocus(null)
            activeDrag = it
            it.onMove(x, y)
            return true
        }
        val h = hits.asReversed().firstOrNull { it.right == right && it.contains(x, y) }
        setFocus(null)
        if (h == null) return super.mouseClicked(click, doubled)
        h.action()
        return true
    }

    override fun mouseDragged(click: MouseButtonEvent, deltaX: Double, deltaY: Double): Boolean {
        val d = activeDrag ?: return super.mouseDragged(click, deltaX, deltaY)
        d.onMove(UiScale.vx(click.x()), UiScale.vx(click.y()))
        return true
    }

    override fun mouseReleased(click: MouseButtonEvent): Boolean {
        val d = activeDrag ?: return super.mouseReleased(click)
        activeDrag = null
        d.onRelease()
        return true
    }

    override fun keyPressed(input: KeyEvent): Boolean {
        val f = focused
        if (f != null) {
            val k = input.key()
            if (k == InputConstants.KEY_ESCAPE || k == InputConstants.KEY_RETURN || k == InputConstants.KEY_NUMPADENTER) { setFocus(null); return true }
            f.keyPressed(input)
            return true
        }
        if (input.key() == InputConstants.KEY_ESCAPE) { onDone(); return true }
        return super.keyPressed(input)
    }

    override fun charTyped(input: CharacterEvent): Boolean {
        val f = focused ?: return super.charTyped(input)
        f.charTyped(input)
        return true
    }
}
