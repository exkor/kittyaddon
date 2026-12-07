package com.exkor.kittyaddon.features.impl.misc

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import net.minecraft.util.StringUtil
import java.util.Optional
import kotlin.math.max
import kotlin.math.min

/**
 * Rich text editing for an item name, as Skyblocker's name editor: select text, then style or colour just that part.
 * Each character keeps its own style. With nothing selected, a style applies to what's typed next.
 */
class NameEditor(private val onChange: (Component?) -> Unit) {
    private class Ch(val s: String, var style: Style)

    private val chars = ArrayList<Ch>()
    var cursor = 0; private set
    private var anchor = 0
    private var insertAs: Style? = null
    var focused = false
    // Where the text was drawn, for clicks
    private var textX = 0; private var textY = 0
    private val font: Font get() = Minecraft.getInstance().font

    val isEmpty get() = chars.isEmpty()
    private val selStart get() = min(cursor, anchor)
    private val selEnd get() = max(cursor, anchor)

    fun load(c: Component) {
        chars.clear()
        c.visit({ style, text ->
            var i = 0
            while (i < text.length) {
                val n = Character.charCount(text.codePointAt(i))
                chars += Ch(text.substring(i, i + n), style)
                i += n
            }
            Optional.empty<Unit>()
        }, Style.EMPTY)
        cursor = chars.size; anchor = cursor; insertAs = null
    }

    fun component(): MutableComponent {
        val out = Component.empty()
        var i = 0
        while (i < chars.size) {
            val style = chars[i].style
            val sb = StringBuilder()
            while (i < chars.size && chars[i].style == style) { sb.append(chars[i].s); i++ }
            // Item names are italic unless told otherwise
            out.append(Component.literal(sb.toString()).setStyle(style.withItalic(style.isItalic)))
        }
        return out
    }

    private fun changed() = onChange(if (chars.all { it.s.isBlank() }) null else component())

    // ---- styling ----

    /** Whether everything selected (or what's typed next) has a format. */
    fun has(f: ChatFormatting): Boolean {
        if (selStart == selEnd) return flag(insertAs ?: styleAtCursor(), f)
        return (selStart until selEnd).all { flag(chars[it].style, f) }
    }

    private fun flag(s: Style, f: ChatFormatting) = when (f) {
        ChatFormatting.BOLD -> s.isBold
        ChatFormatting.ITALIC -> s.isItalic
        ChatFormatting.UNDERLINE -> s.isUnderlined
        ChatFormatting.STRIKETHROUGH -> s.isStrikethrough
        ChatFormatting.OBFUSCATED -> s.isObfuscated
        else -> false
    }

    private fun withFlag(s: Style, f: ChatFormatting, on: Boolean) = when (f) {
        ChatFormatting.BOLD -> s.withBold(on)
        ChatFormatting.ITALIC -> s.withItalic(on)
        ChatFormatting.UNDERLINE -> s.withUnderlined(on)
        ChatFormatting.STRIKETHROUGH -> s.withStrikethrough(on)
        ChatFormatting.OBFUSCATED -> s.withObfuscated(on)
        else -> s
    }

    fun toggle(f: ChatFormatting) {
        val on = !has(f)
        restyle { withFlag(it, f, on) }
    }

    fun color(rgb: Int) = restyle { it.withColor(TextColor.fromRgb(rgb and 0xFFFFFF)) }

    /** Fades the selection from one colour to another, character by character. */
    fun gradient(from: Int, to: Int) {
        if (selStart == selEnd) { color(from); return }
        val n = selEnd - selStart
        for (i in selStart until selEnd) {
            val t = if (n == 1) 0f else (i - selStart).toFloat() / (n - 1)
            chars[i].style = chars[i].style.withColor(TextColor.fromRgb(ItemCustomizer.mix(from, to, t)))
        }
        changed()
    }

    private fun restyle(f: (Style) -> Style) {
        if (selStart == selEnd) { insertAs = f(insertAs ?: styleAtCursor()); return }
        for (i in selStart until selEnd) chars[i].style = f(chars[i].style)
        changed()
    }

    private fun styleAtCursor(): Style = chars.getOrNull(cursor - 1)?.style ?: chars.firstOrNull()?.style ?: Style.EMPTY.withItalic(false)

    // ---- editing ----

    private fun insert(text: String) {
        val clean = StringUtil.filterText(text)
        if (clean.isEmpty() && selStart == selEnd) return
        val style = insertAs ?: (if (selStart < selEnd) chars[selStart].style else styleAtCursor())
        deleteSelection()
        var i = 0
        while (i < clean.length) {
            val n = Character.charCount(clean.codePointAt(i))
            chars.add(cursor++, Ch(clean.substring(i, i + n), style))
            i += n
        }
        anchor = cursor; insertAs = null
        changed()
    }

    private fun deleteSelection(): Boolean {
        if (selStart == selEnd) return false
        for (i in selStart until selEnd) chars.removeAt(selStart)
        cursor = selStart; anchor = cursor
        return true
    }

    private fun wordFrom(i: Int, dir: Int): Int {
        var j = i
        if (dir < 0) { while (j > 0 && chars[j - 1].s.isBlank()) j--; while (j > 0 && chars[j - 1].s.isNotBlank()) j-- }
        else { while (j < chars.size && chars[j].s.isBlank()) j++; while (j < chars.size && chars[j].s.isNotBlank()) j++ }
        return j
    }

    private fun plain(from: Int, to: Int) = chars.subList(from, to).joinToString("") { it.s }

    fun keyPressed(input: KeyEvent): Boolean {
        val shift = input.hasShiftDown(); val ctrl = input.hasControlDownWithQuirk()
        val mc = Minecraft.getInstance()
        when (input.key()) {
            InputConstants.KEY_LEFT, InputConstants.KEY_RIGHT -> {
                val dir = if (input.key() == InputConstants.KEY_LEFT) -1 else 1
                if (!shift && selStart != selEnd) cursor = if (dir < 0) selStart else selEnd
                else cursor = if (ctrl) wordFrom(cursor, dir) else (cursor + dir).coerceIn(0, chars.size)
                if (!shift) anchor = cursor
                insertAs = null
            }
            InputConstants.KEY_HOME -> { cursor = 0; if (!shift) anchor = 0 }
            InputConstants.KEY_END -> { cursor = chars.size; if (!shift) anchor = cursor }
            InputConstants.KEY_BACKSPACE -> {
                if (!deleteSelection() && cursor > 0) {
                    val to = if (ctrl) wordFrom(cursor, -1) else cursor - 1
                    for (i in to until cursor) chars.removeAt(to)
                    cursor = to; anchor = cursor
                }
                changed()
            }
            InputConstants.KEY_DELETE -> {
                if (!deleteSelection() && cursor < chars.size) {
                    val to = if (ctrl) wordFrom(cursor, 1) else cursor + 1
                    for (i in cursor until to) chars.removeAt(cursor)
                }
                changed()
            }
            InputConstants.KEY_A -> if (ctrl) { anchor = 0; cursor = chars.size } else return false
            InputConstants.KEY_C -> if (ctrl) mc.keyboardHandler.clipboard = plain(selStart, selEnd) else return false
            InputConstants.KEY_X -> if (ctrl) { mc.keyboardHandler.clipboard = plain(selStart, selEnd); deleteSelection(); changed() } else return false
            InputConstants.KEY_V -> if (ctrl) insert(mc.keyboardHandler.clipboard) else return false
            else -> return false
        }
        return true
    }

    fun charTyped(input: CharacterEvent): Boolean {
        if (!input.isAllowedChatCharacter) return false
        insert(Character.toString(input.codepoint()))
        return true
    }

    // ---- drawing and mouse ----

    /** Draws the text with its cursor and selection, in the game's layer so every style shows. */
    fun draw(ctx: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int) {
        textX = x + 5; textY = y + (h - 8) / 2
        if (focused && selStart != selEnd) ctx.fill(textX + widthTo(selStart), textY - 1, textX + widthTo(selEnd), textY + 9, 0x802F6FD6.toInt())
        ctx.text(font, component(), textX, textY, -1, true)
        if (focused && (System.currentTimeMillis() / 500) % 2 == 0L) {
            val cx = textX + widthTo(cursor)
            ctx.fill(cx, textY - 1, cx + 1, textY + 9, -1)
        }
    }

    private fun widthTo(i: Int): Int {
        if (i <= 0) return 0
        val c = Component.empty()
        for (k in 0 until i) c.append(Component.literal(chars[k].s).setStyle(chars[k].style))
        return font.width(c)
    }

    private fun indexAt(x: Int): Int {
        var best = 0; var bestD = Int.MAX_VALUE
        for (i in 0..chars.size) {
            val d = kotlin.math.abs(textX + widthTo(i) - x)
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }

    fun click(x: Int, shift: Boolean) { cursor = indexAt(x); if (!shift) anchor = cursor; insertAs = null }
    fun dragTo(x: Int) { cursor = indexAt(x) }
}
