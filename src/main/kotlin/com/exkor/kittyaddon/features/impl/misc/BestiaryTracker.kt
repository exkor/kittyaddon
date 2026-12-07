package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.config.PogObject
import com.exkor.kittyaddon.config.types.SliderSetting
import com.exkor.kittyaddon.config.types.ToggleSetting
import com.exkor.kittyaddon.event.impl.ContainerEvent
import com.exkor.kittyaddon.event.impl.TickEvent
import com.exkor.kittyaddon.features.Feature
import com.exkor.kittyaddon.utils.ChatUtils.removeFormatting
import com.exkor.kittyaddon.utils.items.ItemUtils.lore
import com.exkor.kittyaddon.utils.location.LocationUtils
import com.exkor.kittyaddon.utils.render.Render2D.drawString
import com.exkor.kittyaddon.utils.render.RenderHelper.width
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Inventory
import java.util.Locale

/**
 * Bestiary progress for the mobs around you. Progress is read from the Bestiary menu (/be), so it's as fresh as
 * the last time you opened a mob's page there.
 */
object BestiaryTracker: Feature("Shows bestiary progress for the mobs near you, read from the /be menu.") {
    private val tooltip by ToggleSetting("Kills Left In Menu", true).withDescription("Adds how many kills the next tier needs to bestiary tooltips.")
    private val shown by SliderSetting("Mobs Shown", 3, 1, 8, 1).withDescription("How many nearby mob types the HUD lists.")
    private val range by SliderSetting("Range", 30, 8, 64, 2).withDescription("How far away (blocks) a mob counts as nearby.")

    private val TIER_NAME = Regex("""^(.+?) ([IVXLC]+|\d+)$""")
    private val KILLS = Regex("""Kills: ([\d,]+)""")
    private val PROGRESS = Regex("""([\d,.]+[kKmMbB]?)/([\d,.]+[kKmMbB]?)\s*$""")
    private val NAMETAG = Regex("""^(?:\[Lv\d+] )?(?:[^\w\s\[]+ )?(.+?) [\d,.]+[kKmM]?/[\d,.]+[kKmM]?❤""")

    data class Entry(var tier: Int = 0, var kills: Long = 0, var progress: Long = 0, var needed: Long = 0, var updated: Long = 0)

    private val data = PogObject("bestiary", mutableMapOf<String, Entry>())
    private var nearby = listOf<String>()
    private var ticks = 0

    override fun init() {
        register<ContainerEvent.Open> { ticks = - 10 }

        register<TickEvent.End> {
            ticks ++
            val screen = mc.gui.screen() as? AbstractContainerScreen<*>
            if (screen != null && isBestiary(screen.title.string)) {
                if (ticks % 10 == 0) readMenu(screen)
                return@register
            }
            if (ticks % 20 != 0 || ! LocationUtils.inSkyblock) return@register
            val level = mc.level ?: return@register
            val player = mc.player ?: return@register
            val reach = range.value * range.value.toDouble()
            nearby = level.entitiesForRendering().asSequence()
                .filterIsInstance<ArmorStand>()
                .filter { it.distanceToSqr(player) < reach }
                .mapNotNull { stand -> stand.customName?.string?.removeFormatting()?.let { NAMETAG.find(it)?.groupValues?.get(1) } }
                .filter { it in data.get() }
                .groupingBy { it }.eachCount()
                .entries.sortedByDescending { it.value }.map { it.key }
        }

        register<ContainerEvent.Render.Tooltip> {
            if (! tooltip.value || ! isBestiary(event.screen.title.string)) return@register
            val entry = parse(event.stack.hoverName.string.removeFormatting(), event.stack.lore)?.second ?: return@register
            if (entry.needed <= 0) return@register
            event.lore.add(Component.literal("§d${fmt(entry.needed - entry.progress)} §7kills to the next tier"))
        }

        hudElement("Bestiary", shouldDraw = { LocationUtils.inSkyblock && nearby.isNotEmpty() }) { ctx, example ->
            val lines = if (example) listOf("§a§lBestiary", "§fZombie §7VII §b1,234§7/§b2,500 §8(1,266 left)")
            else buildList {
                add("§a§lBestiary")
                for (name in nearby.take(shown.value)) {
                    val e = data.get()[name] ?: continue
                    add(if (e.needed <= 0) "§f$name §7${roman(e.tier)} §6maxed"
                    else "§f$name §7${roman(e.tier)} §b${fmt(e.progress)}§7/§b${fmt(e.needed)} §8(${fmt(e.needed - e.progress)} left)")
                }
            }
            var y = 0f
            var width = 0f
            for (line in lines) {
                ctx.drawString(line, 0, y)
                width = maxOf(width, line.width().toFloat())
                y += 10
            }
            width to y
        }
    }

    // "Bestiary", "Bestiary ➜ Spider's Den", "Fishing ➜ Spooky", "(2/3) Bestiary ➜ ..." or a search
    private fun isBestiary(title: String) = title.startsWith("Bestiary") || title.contains(" ➜ ") || title == "Search Results"

    private fun readMenu(screen: AbstractContainerScreen<*>) {
        var changed = false
        for (slot in screen.menu.slots) {
            if (slot.container is Inventory || slot.item.isEmpty) continue
            val (name, entry) = parse(slot.item.hoverName.string.removeFormatting(), slot.item.lore) ?: continue
            data.get()[name] = entry
            changed = true
        }
        if (changed) data.save()
    }

    /** A mob's bestiary item: "Zombie VII" with "Kills: 1,234" and a "1,234/2,500" progress bar in its lore. */
    private fun parse(itemName: String, lore: List<String>): Pair<String, Entry>? {
        val plain = lore.map { it.removeFormatting() }
        val kills = plain.firstNotNullOfOrNull { KILLS.find(it) }?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull() ?: return null
        val match = TIER_NAME.find(itemName)
        val name = match?.groupValues?.get(1) ?: itemName
        val tier = match?.groupValues?.get(2)?.let { it.toIntOrNull() ?: fromRoman(it) } ?: 0
        val progressLine = plain.lastOrNull { PROGRESS.containsMatchIn(it) && "Kills" !in it }
        val progress = progressLine?.let { PROGRESS.find(it) }
        return name to Entry(tier, kills, progress?.groupValues?.get(1)?.let(::number) ?: 0, progress?.groupValues?.get(2)?.let(::number) ?: 0,
            System.currentTimeMillis())
    }

    private fun number(s: String): Long {
        val base = s.dropLastWhile { it.isLetter() }.replace(",", "").toDoubleOrNull() ?: return 0
        return (base * when (s.last().lowercaseChar()) { 'k' -> 1_000; 'm' -> 1_000_000; 'b' -> 1_000_000_000; else -> 1 }).toLong()
    }

    private fun fmt(n: Long) = String.format(Locale.ROOT, "%,d", n)

    private val ROMAN = listOf(100 to "C", 90 to "XC", 50 to "L", 40 to "XL", 10 to "X", 9 to "IX", 5 to "V", 4 to "IV", 1 to "I")

    private fun roman(n: Int): String {
        if (n <= 0) return "0"
        var left = n
        return buildString { for ((v, s) in ROMAN) while (left >= v) { append(s); left -= v } }
    }

    private fun fromRoman(s: String): Int {
        val values = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100)
        var total = 0
        for (i in s.indices) {
            val v = values[s[i]] ?: return 0
            val next = s.getOrNull(i + 1)?.let(values::get) ?: 0
            total += if (v < next) - v else v
        }
        return total
    }
}
