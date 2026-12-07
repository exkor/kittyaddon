package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.config.types.ButtonSetting
import com.exkor.kittyaddon.config.types.SliderSetting
import com.exkor.kittyaddon.config.types.ToggleSetting
import com.exkor.kittyaddon.event.impl.ChatMessageEvent
import com.exkor.kittyaddon.event.impl.TickEvent
import com.exkor.kittyaddon.event.impl.WorldChangeEvent
import com.exkor.kittyaddon.features.Feature
import com.exkor.kittyaddon.features.ItemsDb
import com.exkor.kittyaddon.skyblock.Prices
import com.exkor.kittyaddon.utils.ChatUtils.removeFormatting
import com.exkor.kittyaddon.utils.items.ItemUtils.skyblockId
import com.exkor.kittyaddon.utils.location.LocationUtils
import com.exkor.kittyaddon.utils.render.Render2D.drawString
import com.exkor.kittyaddon.utils.render.RenderHelper.width
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent

/**
 * What a fishing session is worth: items that land in your inventory or sacks while you're fishing, valued at
 * bazaar / lowest BIN prices, with coins per hour over the time you actually spent fishing.
 */
object FishingProfit: Feature("Tracks the coins your fishing session made, and per hour.") {
    private val perHour by ToggleSetting("Per Hour", true).withDescription("Shows coins per hour of fishing.")
    private val shown by SliderSetting("Items Shown", 6, 0, 15, 1).withDescription("How many of the most valuable items to list.")
    private val pauseAfter by SliderSetting("Pause After", 60, 15, 300, 15).withDescription("Seconds without casting before the session timer pauses.")
    private val reset by ButtonSetting("Reset Session") { resetSession() }

    private val SACK_LINE = Regex("""([+-])([\d,]+) ([^(\n]+)""")

    /** Item name to (count, coins). */
    private val items = LinkedHashMap<String, Pair<Long, Double>>()
    private var total = 0.0
    private var fishingMs = 0L
    private var lastCastMs = 0L
    private var lastTickMs = 0L
    private var lastScreenMs = 0L
    private var inventory: Map<String, Int>? = null

    override fun init() {
        register<WorldChangeEvent> { inventory = null }

        register<TickEvent.End> {
            if (! LocationUtils.inSkyblock) return@register
            val p = mc.player ?: return@register
            val now = System.currentTimeMillis()
            if (p.fishing != null) lastCastMs = now
            val active = now - lastCastMs < pauseAfter.value * 1000L
            if (active && lastTickMs > 0) fishingMs += (now - lastTickMs).coerceAtMost(1000)
            lastTickMs = now

            // Items moved in from a chest or bought don't count: skip while a menu's open and just after
            if (mc.gui.screen() != null) lastScreenMs = now
            val current = countInventory()
            val before = inventory
            inventory = current
            if (before == null || ! active || now - lastScreenMs < 1500) return@register
            for ((id, count) in current) {
                val gained = count - (before[id] ?: 0)
                if (gained > 0) add(id, displayName(id), gained.toLong())
            }
        }

        register<ChatMessageEvent> {
            if (System.currentTimeMillis() - lastCastMs > pauseAfter.value * 1000L) return@register
            if (! event.unformattedText.startsWith("[Sacks]")) return@register
            for (m in SACK_LINE.findAll(hovers(event.component))) {
                if (m.groupValues[1] != "+") continue
                val n = m.groupValues[2].replace(",", "").toLongOrNull() ?: continue
                val name = m.groupValues[3].trim()
                val id = ItemsDb.idFor(name) ?: ItemsDb.idFor(name.trimStart { ! it.isLetterOrDigit() })
                add(id, name.trimStart { ! it.isLetterOrDigit() }, n)
            }
        }

        hudElement("Fishing Profit", shouldDraw = { LocationUtils.inSkyblock && (items.isNotEmpty() || fishingMs > 0) }) { ctx, example ->
            val lines = if (example) exampleLines() else lines()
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

    private fun countInventory(): Map<String, Int> {
        val counts = HashMap<String, Int>()
        for (stack in player.inventory.nonEquipmentItems) {
            if (stack.isEmpty) continue
            val id = stack.skyblockId.takeUnless { it.isEmpty() } ?: continue
            counts.merge(id, stack.count, Int::plus)
        }
        return counts
    }

    private fun displayName(id: String) = player.inventory.nonEquipmentItems.firstOrNull { it.skyblockId == id }?.hoverName?.string?.removeFormatting() ?: id

    private fun hovers(text: Component): String {
        val out = LinkedHashSet<String>()
        fun walk(c: Component) {
            (c.style.hoverEvent as? HoverEvent.ShowText)?.let { out += it.value().string.removeFormatting() }
            c.siblings.forEach(::walk)
        }
        walk(text)
        return out.joinToString("\n")
    }

    private fun add(id: String?, name: String, count: Long) {
        val price = (id?.let { Prices.get(it) } ?: 0.0) * count
        val prev = items[name]
        items[name] = Pair((prev?.first ?: 0) + count, (prev?.second ?: 0.0) + price)
        total += price
    }

    private fun resetSession() {
        items.clear()
        total = 0.0
        fishingMs = 0
        inventory = null
    }

    private fun lines(): List<String> = buildList {
        add("§b§lFishing Profit")
        add("§7Time §f${formatDuration(fishingMs)}" + if (System.currentTimeMillis() - lastCastMs > pauseAfter.value * 1000L) " §8(paused)" else "")
        add("§7Value §a${Prices.formatCoins(total)}")
        val hours = fishingMs / 3_600_000.0
        if (perHour.value && hours > 1.0 / 60) add("§7Per hour §a${Prices.formatCoins(total / hours)}")
        for ((name, v) in items.entries.sortedByDescending { it.value.second }.take(shown.value)) {
            add("§8 ${v.first}x §f$name §6${Prices.formatCoins(v.second)}")
        }
    }

    private fun exampleLines() = listOf("§b§lFishing Profit", "§7Time §f1h 12m", "§7Value §a4.2M", "§7Per hour §a3.5M",
        "§8 2x §fMagma Lord Fragment §62.1M", "§8 640x §fEnchanted Raw Salmon §61.1M")

    private fun formatDuration(ms: Long): String {
        val minutes = ms / 60_000
        return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m ${(ms / 1000) % 60}s"
    }
}
