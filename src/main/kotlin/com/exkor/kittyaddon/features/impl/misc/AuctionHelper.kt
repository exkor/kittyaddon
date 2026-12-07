package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.config.types.ColorSetting
import com.exkor.kittyaddon.config.types.SliderSetting
import com.exkor.kittyaddon.config.types.ToggleSetting
import com.exkor.kittyaddon.event.impl.ContainerEvent
import com.exkor.kittyaddon.features.Feature
import com.exkor.kittyaddon.skyblock.Prices
import com.exkor.kittyaddon.utils.ChatUtils.removeFormatting
import com.exkor.kittyaddon.utils.ColorUtils.withAlpha
import com.exkor.kittyaddon.utils.items.ItemUtils.lore
import com.exkor.kittyaddon.utils.items.ItemUtils.skyblockId
import com.exkor.kittyaddon.utils.render.Render2D.highlight
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import java.awt.Color
import kotlin.math.roundToInt

/** In the Auction House: how a BIN listing's price compares to the lowest BIN, and deals highlighted. */
object AuctionHelper: Feature("Compares BIN listings in the Auction House to the lowest BIN and highlights deals.") {
    private val tooltip by ToggleSetting("Compare To Lowest BIN", true).withDescription("How much a listing is over or under the lowest BIN, on its tooltip.")
    private val highlightDeals by ToggleSetting("Highlight Deals", true).withDescription("Tints listings priced well under the lowest BIN.")
    private val dealPercent by SliderSetting("Deal Threshold %", 10, 1, 50, 1).withDescription("How far under the lowest BIN a listing has to be.").showIf { highlightDeals.value }
    private val dealColor by ColorSetting("Deal Color", Color(80, 220, 120).withAlpha(110)).showIf { highlightDeals.value }

    private val BIN_PRICE = Regex("""Buy it now: ([\d,]+) coins""")

    override fun init() {
        register<ContainerEvent.Render.Tooltip> {
            if (! tooltip.value || ! inAuctionHouse(event.screen.title.string)) return@register
            val (price, lowest) = compare(event.stack) ?: return@register
            val diff = (price - lowest) / lowest
            val pct = (diff * 100).roundToInt()
            event.lore.add(Component.literal(when {
                pct <= - 1 -> "§a${- pct}% under §7the lowest BIN (§6${Prices.formatCoins(lowest)}§7)"
                pct >= 1 -> "§c$pct% over §7the lowest BIN (§6${Prices.formatCoins(lowest)}§7)"
                else -> "§7About the lowest BIN (§6${Prices.formatCoins(lowest)}§7)"
            }))
        }

        register<ContainerEvent.Render.Slot.Pre> {
            if (! highlightDeals.value || event.slot.container is Inventory || ! inAuctionHouse(event.screen.title.string)) return@register
            val (price, lowest) = compare(event.slot.item) ?: return@register
            if (price <= lowest * (1 - dealPercent.value / 100.0)) event.slot.highlight(event.context, dealColor.value, 3)
        }
    }

    // "Auctions Browser", "Auctions: \"search\"", "BIN Auction View", "Auction View", "Manage Auctions", ...
    private fun inAuctionHouse(title: String) = title.startsWith("Auction") || title == "BIN Auction View" || title == "Manage Auctions"

    /** A BIN listing's price and the item's lowest BIN, or null if it isn't one or has no lowest BIN. */
    private fun compare(stack: ItemStack): Pair<Double, Double>? {
        if (stack.isEmpty) return null
        val price = stack.lore.firstNotNullOfOrNull { BIN_PRICE.find(it.removeFormatting()) }
            ?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull() ?: return null
        val id = stack.skyblockId.takeUnless { it.isEmpty() } ?: return null
        // A stack's listing is for all of it
        val lowest = (Prices.lowestBin(ItemPrices.binId(id)) ?: return null) * stack.count
        return if (lowest > 0) price to lowest else null
    }
}
