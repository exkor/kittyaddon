package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.config.types.ColorSetting
import com.exkor.kittyaddon.config.types.TextInputSetting
import com.exkor.kittyaddon.config.types.ToggleSetting
import com.exkor.kittyaddon.features.Feature
import net.minecraft.ChatFormatting
import net.minecraft.client.multiplayer.PlayerInfo
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FormattedText
import net.minecraft.network.chat.Style
import java.awt.Color
import java.util.Optional
import java.util.WeakHashMap

/**
 * Changes your SkyBlock level, its color and your emblem where you see them (chat and the tab list), or hides
 * everyone's. Others using KittyAddon see your change too with Cosmetics Sync, and you see theirs.
 *
 * Chat reads "[302] ⚚ [MVP+] Name: hi", the tab list "[302] [MVP+] Name ⚚" and the tab's own widget "SB Level: [302]".
 */
object LevelEmblem: Feature("Changes your SkyBlock level, its color and your emblem, or hides everyone's. Cosmetics Sync shares yours with others using KittyAddon.", name = "Level & Emblem") {
    private val customLevel by ToggleSetting("Custom Level").withDescription("Shows your own level as something else.")
    private val level by TextInputSetting("Level", "500").withDescription("What your level shows as. Leave empty to hide it.").showIf { customLevel.value }
    private val customLevelColor by ToggleSetting("Custom Level Color").withDescription("Recolors your own level.")
    private val levelColor by ColorSetting("Level Color", Color(255, 85, 85), false).showIf { customLevelColor.value }
    private val customEmblem by ToggleSetting("Custom Emblem").withDescription("Shows your own emblem as something else, or gives you one.")
    private val emblem by TextInputSetting("Emblem", "⚚").withDescription("Your emblem. Leave empty to hide it.").showIf { customEmblem.value }
    private val emblemColor by ColorSetting("Emblem Color", Color(255, 170, 0), false).showIf { customEmblem.value }
    private val hideLevels by ToggleSetting("Hide Everyone's Levels").withDescription("Hides every SkyBlock level (yours still shows if you changed it).")
    private val hideEmblems by ToggleSetting("Hide Everyone's Emblems").withDescription("Hides every emblem (yours still shows if you changed it).")
    private val inChat by ToggleSetting("In Chat", true)
    private val inTab by ToggleSetting("In Tab List", true)

    /**
     * One player's changed level and emblem: [level] replaces the level when [customLevel] (empty hides it),
     * [levelColor] recolors it, and [emblem] replaces or adds the emblem when [customEmblem] (empty hides it).
     */
    class Look {
        var customLevel = false
        var level = ""
        var levelColor: Int? = null
        var customEmblem = false
        var emblem = ""
        var emblemColor = 0xFFAA00

        fun isEmpty() = !customLevel && levelColor == null && !customEmblem
    }

    /** Your look, as shared with others. */
    fun mine(): Look? {
        if (! enabled) return null
        return Look().apply {
            customLevel = this@LevelEmblem.customLevel.value
            level = this@LevelEmblem.level.value
            levelColor = if (customLevelColor.value) this@LevelEmblem.levelColor.value.rgb and 0xFFFFFF else null
            customEmblem = this@LevelEmblem.customEmblem.value
            emblem = this@LevelEmblem.emblem.value
            emblemColor = this@LevelEmblem.emblemColor.value.rgb and 0xFFFFFF
        }.takeUnless { it.isEmpty() }
    }

    /** Whose changes apply to a name: yours, or another KittyAddon player's from Cosmetics Sync. */
    private fun lookFor(name: String): Look? = if (name == ownName()) mine() else CosmeticsSync.levelLook(name)

    // With this off, others' shared looks still show; your own changes and the hiding don't
    private fun active(inPlace: Boolean) = if (enabled) inPlace else CosmeticsSync.hasLevelLooks()
    private fun hideLevels() = enabled && hideLevels.value
    private fun hideEmblems() = enabled && hideEmblems.value

    // Single symbols around the name that aren't emblems: ironman, bingo and the Crimson Isle factions
    private val NOT_EMBLEMS = setOf("♲", "Ⓑ", "ቾ", "⚒")

    private val CHAT = Regex("""^\[(\d+)] (?:([^\w\s\[]) )?(?:\[[^\]]+] )?(\w{1,16})\b""")
    private val TAB = Regex("""^\[(\d+)] (?:\[[^\]]+] )?(\w{1,16})((?: [^\w\s(\[])*)""")
    private val TAB_WIDGET = Regex("""^\s*SB Level: \[(\d+)]""")

    private val tabCache = WeakHashMap<PlayerInfo, Triple<Component?, String, Component>>()

    @JvmStatic
    fun chat(message: Component): Component {
        if (! active(inChat.value)) return message
        return edit(message) { text ->
            val m = CHAT.find(text) ?: return@edit
            val look = lookFor(m.groupValues[3])
            level(m.groups[1]!!.range, look)
            val e = m.groups[2]
            when {
                e != null -> emblem(e.range.first .. e.range.last + 1, e.range.first, look)
                look != null && look.customEmblem && look.emblem.isNotEmpty() -> insert(m.groups[3]!!.range.first.let { nameStart ->
                    // Before the rank if there is one
                    text.lastIndexOf('[', nameStart).takeIf { it > m.groups[1]!!.range.last + 1 } ?: nameStart
                }, look.emblem + " ", look.emblemColor)
            }
        }
    }

    /** The tab list asks for every name every frame, so the result is kept until the line or the settings change. */
    @JvmStatic
    fun tabName(info: PlayerInfo, name: Component): Component {
        if (! active(inTab.value)) return name
        val key = settingsKey()
        // Only lines with their own display name are cached; without one the name comes from the team and can change
        val source = info.tabListDisplayName
        if (source != null) tabCache[info]?.let { (cached, k, result) -> if (cached === source && k == key) return result }
        val result = edit(name) { text ->
            TAB_WIDGET.find(text)?.let { level(it.groups[1]!!.range, mine()); return@edit }
            val m = TAB.find(text) ?: return@edit
            val look = lookFor(m.groupValues[2])
            level(m.groups[1]!!.range, look)
            // The emblem is the first symbol after the name that isn't ironman, bingo or a faction
            val suffix = m.groups[3]!!
            var found = false
            var i = suffix.range.first
            while (i < suffix.range.last) {
                val symbol = text[i + 1].toString()
                if (symbol !in NOT_EMBLEMS) {
                    emblem(i .. i + 1, i + 1, look)
                    found = true
                    break
                }
                i += 2
            }
            if (! found && look != null && look.customEmblem && look.emblem.isNotEmpty()) insert(m.groups[2]!!.range.last + 1, " " + look.emblem, look.emblemColor)
        }
        if (source != null) tabCache[info] = Triple(source, key, result)
        return result
    }

    private fun ownName() = mc.player?.name?.string

    private fun settingsKey() = "$enabled${customLevel.value}${level.value}${customLevelColor.value}${levelColor.value.rgb}${customEmblem.value}" +
        "${emblem.value}${emblemColor.value.rgb}${hideLevels.value}${hideEmblems.value}${CosmeticsSync.levelLooksVersion()}"

    /** The level's digits are at [digits]; the brackets and the space after are around them. */
    private fun Edits.level(digits: IntRange, look: Look?) {
        val whole = digits.first - 1 .. digits.last + 2
        if (look != null && look.customLevel) {
            if (look.level.isEmpty()) remove(whole)
            else replace(digits, look.level, look.levelColor)
        }
        else if (look?.levelColor != null) replace(digits, null, look.levelColor)
        else if (hideLevels()) remove(whole)
    }

    /** [whole] is the emblem with its space, [symbol] where the emblem itself is. */
    private fun Edits.emblem(whole: IntRange, symbol: Int, look: Look?) {
        if (look != null && look.customEmblem) {
            if (look.emblem.isEmpty()) remove(whole)
            else replace(symbol .. symbol, look.emblem, look.emblemColor)
        }
        else if (hideEmblems()) remove(whole)
    }

    /**
     * Edits a component's plain text while keeping each character's style (colors, hover and click), so a chat
     * line still works the same afterwards. Returns the original when nothing changed.
     */
    private fun edit(component: Component, block: Edits.(String) -> Unit): Component {
        val text = StringBuilder()
        val styles = ArrayList<Style>()
        component.visit(FormattedText.StyledContentConsumer<Unit> { base, s ->
            // Hypixel still sends some text with § codes in it
            var style = base
            var i = 0
            while (i < s.length) {
                if (s[i] == '§' && i + 1 < s.length) {
                    val format = ChatFormatting.getByCode(s[i + 1])
                    if (format != null) {
                        style = if (format == ChatFormatting.RESET) base else style.applyLegacyFormat(format)
                        i += 2
                        continue
                    }
                }
                text.append(s[i])
                styles.add(style)
                i ++
            }
            Optional.empty()
        }, Style.EMPTY)

        val edits = Edits().apply { block(text.toString()) }
        if (edits.list.isEmpty()) return component

        // Apply from the end so earlier positions stay put
        for (e in edits.list.sortedByDescending { it.range.first }) {
            val first = e.range.first.coerceIn(0, text.length)
            val end = (e.range.last + 1).coerceIn(first, text.length)
            val baseStyle = styles.getOrNull(first) ?: styles.getOrNull(first - 1) ?: Style.EMPTY
            val style = e.color?.let { baseStyle.withColor(it) } ?: baseStyle
            if (e.text == null) {
                for (i in first until end) styles[i] = style
                continue
            }
            text.replace(first, end, e.text)
            styles.subList(first, end).clear()
            styles.addAll(first, List(e.text.length) { style })
        }

        val out = Component.empty()
        var start = 0
        for (i in 1 .. text.length) {
            if (i == text.length || styles[i] != styles[start]) {
                out.append(Component.literal(text.substring(start, i)).setStyle(styles[start]))
                start = i
            }
        }
        return out
    }

    private class Edits {
        /** [text] null keeps the text and only recolors it. */
        class Edit(val range: IntRange, val text: String?, val color: Int?)
        val list = mutableListOf<Edit>()
        fun replace(range: IntRange, text: String?, color: Int?) { list += Edit(range, text, color) }
        fun remove(range: IntRange) { list += Edit(range, "", null) }
        fun insert(at: Int, text: String, color: Int) { list += Edit(at until at, text, color) }
    }
}
