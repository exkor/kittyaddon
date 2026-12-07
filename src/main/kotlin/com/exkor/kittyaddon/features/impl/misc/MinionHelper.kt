package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.config.PogObject
import com.exkor.kittyaddon.config.types.ColorSetting
import com.exkor.kittyaddon.config.types.ToggleSetting
import com.exkor.kittyaddon.event.impl.ContainerEvent
import com.exkor.kittyaddon.event.impl.ScreenEvent
import com.exkor.kittyaddon.event.impl.TickEvent
import com.exkor.kittyaddon.features.Feature
import com.exkor.kittyaddon.mixin.hooks.IAbstractContainerScreen
import com.exkor.kittyaddon.skyblock.Prices
import com.exkor.kittyaddon.utils.ChatUtils.removeFormatting
import com.exkor.kittyaddon.utils.ColorUtils.withAlpha
import com.exkor.kittyaddon.utils.items.ItemUtils.lore
import com.exkor.kittyaddon.utils.items.ItemUtils.skyblockId
import com.exkor.kittyaddon.utils.render.Render2D.drawPanel
import com.exkor.kittyaddon.utils.render.Render2D.drawString
import com.exkor.kittyaddon.utils.render.Render2D.highlight
import com.exkor.kittyaddon.utils.render.RenderHelper.width
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.Items
import java.awt.Color

/**
 * In a minion's menu: how full its storage is, what's in it worth, how long its fuel has left, and coins per hour
 * since you last emptied it (remembered per minion).
 */
object MinionHelper: Feature("Shows storage, value, fuel and coins per hour in a minion's menu.") {
    private val highlightFull by ToggleSetting("Highlight Full Storage", true).withDescription("Tints the storage red when every slot is full.")
    private val fullColor by ColorSetting("Full Color", Color(255, 70, 70).withAlpha(90)).showIf { highlightFull.value }
    private val perHour by ToggleSetting("Coins Per Hour", true).withDescription("Coins per hour since you last emptied this minion.")

    private val TITLE = Regex("""^(.+ Minion) ([IVX]+)$""")
    private val TIME_LEFT = Regex("""Time Remaining: (.+)""")
    private const val FUEL_SLOT = 19

    /** When each minion was last emptied, by position. */
    private val collected = PogObject("minions", mutableMapOf<String, Long>())

    private var minion: String? = null
    private var key: String? = null
    private var wasEmpty = true
    private var info: Info? = null

    private class Info(val used: Int, val total: Int, val value: Double, val fuel: String?)

    override fun init() {
        register<ContainerEvent.Open> {
            minion = TITLE.find(event.screen.title.string)?.groupValues?.get(0)
            // You open a minion by clicking it, so it's what you're looking at
            key = minion?.let { mc.crosshairPickEntity?.blockPosition()?.let { "${it.x},${it.y},${it.z}" } }
            wasEmpty = true
            info = null
        }
        register<ContainerEvent.Close> { minion = null; info = null }

        register<TickEvent.End> {
            val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return@register
            if (minion == null) return@register
            val storage = storageSlots(screen)
            var used = 0
            var value = 0.0
            for (slot in storage) {
                if (slot.item.isEmpty) continue
                used ++
                value += (Prices.get(slot.item.skyblockId) ?: 0.0) * slot.item.count
            }
            // Slot 19 holds the fuel: its time left if the lore says, else just what it is
            val fuelStack = chest(screen).getOrNull(FUEL_SLOT)?.item?.takeUnless { it.isEmpty || isLocked(it) }
            val fuel = fuelStack?.let { f -> f.lore.firstNotNullOfOrNull { TIME_LEFT.find(it.removeFormatting())?.groupValues?.get(1) } ?: f.hoverName.string.removeFormatting() }
            info = Info(used, storage.size, value, fuel)

            // Emptied it: the clock starts again
            val k = key ?: return@register
            if (used == 0 && ! wasEmpty) collected.get()[k] = System.currentTimeMillis()
            if (used == 0 && k !in collected.get()) collected.get()[k] = System.currentTimeMillis()
            wasEmpty = used == 0
        }

        register<ContainerEvent.Render.Slot.Pre> {
            val i = info ?: return@register
            if (! highlightFull.value || i.total == 0 || i.used < i.total) return@register
            if (event.slot in storageSlots(event.screen)) event.slot.highlight(event.context, fullColor.value, 2)
        }

        register<ScreenEvent.PostRender> {
            val i = info ?: return@register
            val screen = event.screen as? AbstractContainerScreen<*> ?: return@register
            val lines = buildList {
                add("§d§l$minion")
                add("§7Storage ${if (i.used >= i.total && i.total > 0) "§c" else "§f"}${i.used}/${i.total}" + if (i.used >= i.total && i.total > 0) " §c(full!)" else "")
                add("§7Value §6${Prices.formatCoins(i.value)}")
                add("§7Fuel §f${i.fuel ?: "none"}")
                if (perHour.value) {
                    val since = key?.let { collected.get()[it] }
                    val hours = since?.let { (System.currentTimeMillis() - it) / 3_600_000.0 }
                    add(when {
                        hours == null -> "§8Empty it once to track per hour"
                        hours < 1.0 / 60 -> "§7Per hour §8waiting..."
                        else -> "§7Per hour §a${Prices.formatCoins(i.value / hours)}"
                    })
                }
            }
            val width = lines.maxOf { it.width() } + 12
            val height = lines.size * 10 + 8
            val left = (screen as IAbstractContainerScreen).leftPos
            val top = (screen as IAbstractContainerScreen).topPos
            val x = (left - width - 6).coerceAtLeast(2)
            event.context.drawPanel(x, top, width, height)
            lines.forEachIndexed { n, line -> event.context.drawString(line, x + 6, top + 5 + n * 10) }
        }
    }

    private fun chest(screen: AbstractContainerScreen<*>): List<Slot> = screen.menu.slots.filter { it.container !is Inventory }

    /** The storage block on the right: every slot from column 3 on in rows 2-4 that isn't a locked pane. */
    private fun storageSlots(screen: AbstractContainerScreen<*>): List<Slot> = chest(screen).filter { slot ->
        val row = slot.index / 9
        val col = slot.index % 9
        row in 2 .. 4 && col in 3 .. 7 && ! isLocked(slot)
    }

    private fun isLocked(slot: Slot) = isLocked(slot.item)
    private fun isLocked(stack: net.minecraft.world.item.ItemStack) = stack.item.toString().endsWith("stained_glass_pane") || stack.item == Items.GLASS_PANE
}
