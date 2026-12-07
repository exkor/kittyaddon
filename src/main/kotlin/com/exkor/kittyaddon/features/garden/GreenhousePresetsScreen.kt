package com.exkor.kittyaddon.features.garden

import com.exkor.kittyaddon.menu.HasUiOverlay
import com.exkor.kittyaddon.menu.ScreenTheme
import com.exkor.kittyaddon.menu.UiRecorder
import com.exkor.kittyaddon.menu.UiRenderer
import com.exkor.kittyaddon.menu.UiScale
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import kotlin.math.max
import kotlin.math.min

// Popup editor for greenhouse layout presets (Skyblocker's Greenhouse Plot Presets): a name and a link per row
class GreenhousePresetsScreen(private val parent: Screen?) : Screen(Component.literal("Greenhouse Presets")), HasUiOverlay {

    companion object {
        fun open() {
            val mc = Minecraft.getInstance()
            val parent = mc.gui.screen()
            mc.schedule { mc.gui.setScreen(GreenhousePresetsScreen(parent)) }
        }

        private val ACCENT = ScreenTheme.ACCENT
        private val TEXT = ScreenTheme.TEXT_COLOR
        private val SUB = ScreenTheme.SUBTEXT_COLOR
        private val BG_PANEL = 0xF20E1016.toInt()
        private val BG_SECTION = 0xFF171A22.toInt()
        private val BORDER = 0xFF2A2D38.toInt()
        private val FIELD_BG = 0xFF1A1E26.toInt()
        private val FIELD_BORDER = 0xFF2E333D.toInt()
        private val BAD = 0xFFFF5555.toInt()
        private val DIM = 0xFF5C6673.toInt()
        private val DARK_TEXT = 0xFF06110F.toInt()

        private const val HEADER_H = 44
        private const val FOOTER_H = 32
        private const val ROW_H = 24
    }

    private class Row(val name: EditBox, val link: EditBox)
    private class Hit(val x: Int, val y: Int, val w: Int, val h: Int, val action: () -> Unit) {
        fun contains(mx: Int, my: Int) = mx >= x && mx < x + w && my >= y && my < y + h
    }

    private val rows = ArrayList<Row>()
    // Whether a link decodes, so the check doesn't run every frame
    private val valid = HashMap<String, Boolean>()
    private var loaded = false
    private var saved = false

    private var px = 0; private var py = 0; private var pw = 0; private var ph = 0
    private var mx = 0; private var my = 0
    private var scroll = 0; private var maxScroll = 0
    private val hits = ArrayList<Hit>()
    private var clip: IntArray? = null
    private var focused: EditBox? = null

    override fun init() {
        if (!loaded) {
            for ((name, link) in Greenhouse.presets()) rows += Row(mkField(name, 64), mkField(link, 2048))
            if (rows.isEmpty()) addRow()
            loaded = true
        }
        val f = UiScale.factor()
        val vw = (width / f).toInt(); val vh = (height / f).toInt()
        pw = min(520, vw - 16); ph = min(360, vh - 16)
        px = (vw - pw) / 2; py = max(8, (vh - ph) / 2)
    }

    private fun mkField(v: String, maxLength: Int) = EditBox(font, 0, 0, 100, 18, Component.literal("")).also {
        it.setMaxLength(maxLength); it.setBordered(false); it.setValue(v)
    }

    private fun addRow() {
        val row = Row(mkField("", 64), mkField("", 2048))
        rows += row
        setFocus(row.name)
        scroll = Int.MAX_VALUE
    }

    private fun save() {
        if (saved) return
        saved = true
        val out = LinkedHashMap<String, String>()
        for (r in rows) {
            val name = r.name.value.trim()
            val link = r.link.value.trim()
            if (name.isNotEmpty() && link.isNotEmpty()) out[name] = link
        }
        Greenhouse.savePresets(out)
    }

    override fun onClose() {
        save()
        minecraft.gui.setScreen(parent)
    }

    override fun removed() {
        save()
        super.removed()
    }

    override fun isPauseScreen(): Boolean = false

    override fun paintUiOverlay() {
        UiRenderer.paint(width, height, UiScale.factor())
    }

    // ---- drawing ----

    override fun extractRenderState(ctx: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        mx = UiScale.vx(mouseX); my = UiScale.vx(mouseY)
        UiRecorder.clear()
        hits.clear()
        drawFrame()
        drawBody()
        super.extractRenderState(ctx, mx, my, delta)
    }

    private fun drawFrame() {
        UiRecorder.dropShadow(px.toFloat(), py.toFloat(), pw.toFloat(), ph.toFloat(), 10f, 16f, 0x70000000)
        ScreenTheme.nPanel(px, py, px + pw, py + ph, 10, BG_PANEL, BORDER)
        UiRecorder.fillRectTopRounded(px + 1f, py + 1f, pw - 2f, HEADER_H - 1f, 9f, BG_SECTION)
        ScreenTheme.nRect(px, py + HEADER_H, pw, 1, BORDER)
        UiRecorder.textBold("Greenhouse Presets", px + 14f, py + 11f, 10f, TEXT)
        text("Save SkyMutations or SkyShards links by name, then /ka greenhouse paste <name>.", px + 14f, py + 26f, 7f, SUB)

        val fy = py + ph - FOOTER_H
        ScreenTheme.nRect(px, fy, pw, 1, BORDER)
        text("Rows without a name or link are dropped", px + 14f, fy + 13f, 7f, DIM)
        button("Done", px + pw - 14 - 72, fy + 6, 72, 20, primary = true) { onClose() }
        button("Add Preset", px + pw - 14 - 72 - 8 - 72, fy + 6, 72, 20) { addRow() }
    }

    private fun drawBody() {
        val bx = px + 14; val bw = pw - 28
        val top = py + HEADER_H + 8
        val bh = py + ph - FOOTER_H - 6 - top
        val nameW = 110
        val btnW = 40
        val linkW = bw - nameW - 6 - 2 * (btnW + 4)

        text("NAME", bx.toFloat(), top.toFloat(), 7f, ACCENT)
        text("LINK", bx + nameW + 6f, top.toFloat(), 7f, ACCENT)

        val ly = top + 12
        val lh = bh - 12
        maxScroll = max(0, rows.size * ROW_H - lh)
        scroll = scroll.coerceIn(0, maxScroll)
        pushClip(bx, ly, bw, lh)
        var y = ly - scroll
        for (r in rows.toList()) {
            field(r.name, bx, y, nameW, 18, "Name", false)
            val link = r.link.value.trim()
            val bad = link.isNotEmpty() && !valid.getOrPut(link) { GreenhouseLayouts.decode(link) != null }
            field(r.link, bx + nameW + 6, y, linkW, 18, "SkyMutations/SkyShards link", bad)
            var x = bx + nameW + 6 + linkW + 4
            button("Paste", x, y, btnW, 18) { pasteRow(r) }
            x += btnW + 4
            button("Remove", x, y, btnW, 18) { rows.remove(r); if (focused === r.name || focused === r.link) setFocus(null) }
            y += ROW_H
        }
        if (rows.isEmpty()) text("No presets. Press Add Preset.", bx.toFloat(), ly + 4f, 7.5f, DIM)
        popClip()
    }

    private fun pasteRow(r: Row) {
        val link = r.link.value.trim()
        if (link.isEmpty()) return
        save()
        minecraft.gui.setScreen(null)
        Greenhouse.paste(link)
    }

    // ---- widgets ----

    private fun text(s: String, x: Float, y: Float, size: Float, color: Int) = UiRecorder.text(s, x, y, size, color)
    private fun tw(s: String, size: Float): Float = UiRecorder.textWidth(s, size)

    private fun inside(x: Int, y: Int, w: Int, h: Int): Boolean {
        val c = clip
        if (c != null && (mx < c[0] || my < c[1] || mx >= c[0] + c[2] || my >= c[1] + c[3])) return false
        return mx >= x && mx < x + w && my >= y && my < y + h
    }

    private fun hit(x: Int, y: Int, w: Int, h: Int, action: () -> Unit) {
        var x0 = x; var y0 = y; var x1 = x + w; var y1 = y + h
        clip?.let { c -> x0 = max(x0, c[0]); y0 = max(y0, c[1]); x1 = min(x1, c[0] + c[2]); y1 = min(y1, c[1] + c[3]) }
        if (x1 <= x0 || y1 <= y0) return
        hits.add(Hit(x0, y0, x1 - x0, y1 - y0, action))
    }

    private fun pushClip(x: Int, y: Int, w: Int, h: Int) {
        clip = intArrayOf(x, y, w, h)
        UiRecorder.pushScissor(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat())
    }

    private fun popClip() {
        clip = null
        UiRecorder.popScissor()
    }

    private fun setFocus(f: EditBox?) {
        focused?.isFocused = false
        focused = f
        f?.isFocused = true
    }

    private fun field(f: EditBox, x: Int, y: Int, w: Int, h: Int, placeholder: String, bad: Boolean) {
        val foc = focused === f
        ScreenTheme.nRoundedRectRing(x, y, w, h, 4, 1, FIELD_BG, if (bad) BAD else if (foc) ACCENT else FIELD_BORDER)
        if (f.value.isEmpty() && !foc) text(placeholder, x + 4f, y + (h - 7.5f) / 2f, 7.5f, DIM)
        else ScreenTheme.nTextFieldContent(f, foc, x, y, w, h, 8f)
        hit(x, y, w, h) { setFocus(f) }
    }

    private fun button(label: String, x: Int, y: Int, w: Int, h: Int, primary: Boolean = false, action: () -> Unit) {
        val hov = inside(x, y, w, h)
        if (primary) ScreenTheme.nRoundedRect(x, y, w, h, h / 2, if (hov) ScreenTheme.ACCENT_HOVER else ACCENT)
        else ScreenTheme.nRoundedRectRing(x, y, w, h, 5, 1, FIELD_BG, if (hov) ACCENT else FIELD_BORDER)
        text(label, x + (w - tw(label, 7.5f)) / 2f, y + (h - 7.5f) / 2f, 7.5f, if (primary) DARK_TEXT else TEXT)
        hit(x, y, w, h, action)
    }

    // ---- input ----

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        val x = UiScale.vx(click.x()); val y = UiScale.vx(click.y())
        val h = hits.asReversed().firstOrNull { it.contains(x, y) }
        if (h == null) { setFocus(null); return super.mouseClicked(click, doubled) }
        setFocus(null)
        h.action()
        return true
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        scroll = (scroll - (verticalAmount * 18).toInt()).coerceIn(0, maxScroll)
        return true
    }

    override fun keyPressed(input: KeyEvent): Boolean {
        val f = focused
        if (f != null) {
            val k = input.key()
            if (k == InputConstants.KEY_ESCAPE || k == InputConstants.KEY_RETURN || k == InputConstants.KEY_NUMPADENTER) { setFocus(null); return true }
            // Tab moves from a name to its link
            if (k == InputConstants.KEY_TAB) { rows.firstOrNull { it.name === f }?.let { setFocus(it.link); return true } }
            f.keyPressed(input)
            return true
        }
        if (input.key() == InputConstants.KEY_ESCAPE) { onClose(); return true }
        return super.keyPressed(input)
    }

    override fun charTyped(input: CharacterEvent): Boolean {
        val f = focused ?: return super.charTyped(input)
        f.charTyped(input)
        return true
    }
}
