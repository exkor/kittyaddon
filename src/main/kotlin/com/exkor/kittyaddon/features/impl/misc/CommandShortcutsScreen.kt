package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.menu.KittyUiScreen
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import kotlin.math.max

/**
 * The shortcut list: click one to change or delete it in the fields at the top, or fill them in to add a new one.
 * Changes save as they're made.
 */
class CommandShortcutsScreen(parent: Screen?) : KittyUiScreen("Command Shortcuts", parent) {
    private companion object {
        const val ROW_H = 18
    }

    private val shortcut = field("", 32)
    private val command = field("", 256)
    private val search = field("", 64) { scroll = 0 }
    // The shortcut being changed, or null when adding one
    private var editing: String? = null
    private var confirmReset = false
    private var scroll = 0
    private var maxScroll = 0

    override fun panelSize() = 460 to 360

    override fun onDone() = minecraft.gui.setScreen(parent)

    override fun init() {
        super.init()
        setFocus(search)
    }

    private fun cleanShortcut() = shortcut.value.trim().removePrefix("/").lowercase()
    private fun cleanCommand() = command.value.trim().removePrefix("/")
    private fun shortcutOk() = cleanShortcut().let { it.isNotEmpty() && ' ' !in it }

    private fun select(name: String?) {
        editing = name
        shortcut.value = name ?: ""
        command.value = name?.let { CommandShortcuts.all()[it] } ?: ""
        setFocus(if (name == null) shortcut else command)
    }

    private fun save() {
        if (!shortcutOk() || cleanCommand().isEmpty()) return
        val name = cleanShortcut()
        editing?.takeIf { it != name }?.let { CommandShortcuts.remove(it) }
        CommandShortcuts.put(name, cleanCommand())
        select(null)
    }

    override fun draw(ctx: GuiGraphicsExtractor) {
        header("Command Shortcuts", "Type /<shortcut> on Hypixel to run its command. Anything after it is added on.")
        val fy = footerLine()
        text(if (CommandShortcuts.enabled) "${CommandShortcuts.all().size} shortcuts" else "Command Shortcuts is off in the menu (General)",
            px + 14f, fy + 13f, 7f, if (CommandShortcuts.enabled) DIM else BAD)
        button("Done", px + pw - 14 - 72, fy + 6, 72, 20, primary = true) { onDone() }
        button(if (confirmReset) "Click to confirm" else "Reset to Defaults", px + pw - 14 - 72 - 8 - 110, fy + 6, 110, 20) {
            if (confirmReset) { CommandShortcuts.reset(); select(null); confirmReset = false } else confirmReset = true
        }

        // The editor: shortcut, what it runs, then Save (and Delete for an existing one)
        val x = px + 14; var y = py + HEADER_H + 10
        val w = pw - 28
        text(if (editing == null) "NEW SHORTCUT" else "EDITING /$editing", x.toFloat(), y.toFloat(), 7f, ACCENT)
        y += 11
        val sw = 90
        text("/", x.toFloat(), y + 5f, 8f, SUB)
        drawField(shortcut, x + 8, y, sw, 18, "shortcut", shortcut.value.isNotBlank() && !shortcutOk())
        text("runs  /", x + sw + 16f, y + 5f, 7.5f, SUB)
        val cx = x + sw + 16 + tw("runs  /", 7.5f).toInt() + 4
        val bw = 56
        val buttons = if (editing != null) bw * 2 + 6 else bw
        drawField(command, cx, y, x + w - buttons - 8 - cx, 18, "warp hub")
        val ok = shortcutOk() && cleanCommand().isNotEmpty()
        button(if (editing == null) "Add" else "Save", x + w - buttons, y, bw, 18, primary = ok, enabled = ok) { save() }
        if (editing != null) button("Delete", x + w - bw, y, bw, 18) { CommandShortcuts.remove(editing!!); select(null) }
        val clash = cleanShortcut().takeIf { it != editing && it in CommandShortcuts.all() }
        if (clash != null) text("/$clash already exists; saving replaces it.", x.toFloat(), y + 22f, 6.5f, BAD)
        y += 34

        // The list
        drawField(search, x, y, w, 18, "Search shortcuts...")
        y += 24
        val h = fy - 6 - y
        val q = search.value.trim().removePrefix("/").lowercase()
        val shown = CommandShortcuts.all().entries.sortedBy { it.key }
            .filter { q.isEmpty() || q in it.key || q in it.value.lowercase() }
        maxScroll = max(0, shown.size * ROW_H - h)
        scroll = scroll.coerceIn(0, maxScroll)
        box(ctx, x, y, w, h)
        pushClip(ctx, x, y, w, h)
        val first = scroll / ROW_H
        for (i in first until minOf(shown.size, first + h / ROW_H + 2)) {
            val (name, cmd) = shown[i]
            val ry = y + i * ROW_H - scroll
            val on = name == editing
            if (on || inside(x, ry, w, ROW_H)) rect(x, ry, w, ROW_H, if (on) 0xFF22303A.toInt() else ROW_HOVER)
            text("/$name", x + 8f, ry + 5.5f, 7.5f, ACCENT)
            text("/$cmd", x + 120f, ry + 5.5f, 7.5f, TEXT)
            hit(x, ry, w, ROW_H) { select(name); confirmReset = false }
        }
        if (shown.isEmpty()) text("No shortcuts match.", x + 8f, y + 6f, 7.5f, DIM)
        popClip(ctx)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        scroll = (scroll - (verticalAmount * ROW_H * 2).toInt()).coerceIn(0, maxScroll)
        return true
    }

    override fun keyPressed(input: KeyEvent): Boolean {
        if ((input.key() == InputConstants.KEY_RETURN || input.key() == InputConstants.KEY_NUMPADENTER) && (focused === shortcut || focused === command)) {
            save(); return true
        }
        return super.keyPressed(input)
    }
}
