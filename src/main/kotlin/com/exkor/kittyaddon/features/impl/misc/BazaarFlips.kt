package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.config.types.SliderSetting
import com.exkor.kittyaddon.config.types.ToggleSetting
import com.exkor.kittyaddon.event.impl.ContainerEvent
import com.exkor.kittyaddon.features.Feature
import com.exkor.kittyaddon.init.NetworkLoop
import com.exkor.kittyaddon.skyblock.Prices
import com.exkor.kittyaddon.utils.ChatUtils
import com.exkor.kittyaddon.utils.items.ItemUtils.skyblockId
import net.minecraft.network.chat.Component
import java.util.Locale

/**
 * Bazaar flipping: the margin between buy orders and sell offers, after tax, with how much the item trades. On
 * bazaar tooltips, and `/kittyaddon flips` for the best ones right now.
 */
object BazaarFlips: Feature("Shows the flip margin and volume on bazaar items, and /kittyaddon flips lists the best flips.") {
    private val tooltip by ToggleSetting("Tooltip", true).withDescription("Margin, tax and weekly volume on items in the Bazaar.")
    private val tax by SliderSetting("Tax %", 1.25f, 0f, 2f, 0.125f).withDescription("The bazaar's cut of your sell offers (lower with the Bazaar Flipper account upgrade).")
    private val minVolume by SliderSetting("Min Volume / Hour", 200, 0, 5000, 50).withDescription("Flips trading less than this each hour (the slower side) aren't listed.")
    private val shown by SliderSetting("Flips Listed", 10, 3, 25, 1).withDescription("How many flips /kittyaddon flips shows.")

    override fun init() {
        register<ContainerEvent.Render.Tooltip> {
            if (! tooltip.value || ! event.screen.title.string.let { it.startsWith("Bazaar") || " ➜ " in it }) return@register
            val product = Prices.bazaar(event.stack.skyblockId) ?: return@register
            if (product.sell <= 0 || product.buy <= 0) return@register
            val profit = profit(product)
            val color = if (profit > 0) "§a" else "§c"
            event.lore.add(Component.literal(""))
            event.lore.add(Component.literal("§d§lFlip §7margin $color${Prices.formatCoins(profit)} §8(${pct(profit / product.sell)} after tax)"))
            event.lore.add(Component.literal("§7Volume §f${num(product.sellWeek)} §7sold, §f${num(product.buyWeek)} §7bought this week"))
        }
    }

    /** Coins per item: sell offer at the buy price minus tax, less the buy order at the sell price. */
    private fun profit(p: Prices.Product) = p.buy * (1 - tax.value / 100.0) - p.sell

    /** Items an hour on the slower side, since that's how fast a flip actually fills. */
    private fun perHour(p: Prices.Product) = minOf(p.sellWeek, p.buyWeek) / 168.0

    /** The flips that earn the most per hour, assuming you get a fair share of the slower side. */
    fun printTop() {
        if (! enabled) return ChatUtils.modMessage("&cTurn on Bazaar Flips in the menu first.")
        val names = NetworkLoop.nameToIdMap.entries.associate { (name, id) -> id to name }
        val flips = Prices.bazaarProducts()
            .filter { it.sell > 0 && it.buy > 0 && profit(it) > 0 && perHour(it) >= minVolume.value }
            .sortedByDescending { profit(it) * perHour(it) }
            .take(shown.value)
        if (flips.isEmpty()) return ChatUtils.modMessage("&7No flips right now (prices may still be loading).")
        ChatUtils.modMessage("&d&lBest bazaar flips &7(margin after tax, items/hour):")
        flips.forEachIndexed { i, p ->
            val name = names[p.id] ?: p.id.lowercase().split('_').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
            ChatUtils.clickableChat(
                "&7${i + 1}. &f$name &a+${Prices.formatCoins(profit(p))} &8(${pct(profit(p) / p.sell)}) &7${num(perHour(p).toLong())}/h",
                command = "/bz $name",
                hover = "&7Buy order &6${Prices.formatCoins(p.sell)}\n&7Sell offer &6${Prices.formatCoins(p.buy)}\n&eClick to open it in the Bazaar"
            )
        }
    }

    private fun pct(f: Double) = String.format(Locale.ROOT, "%.1f%%", f * 100)
    private fun num(n: Long) = String.format(Locale.ROOT, "%,d", n)
}
