package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.config.types.ToggleSetting
import com.exkor.kittyaddon.event.impl.ContainerEvent
import com.exkor.kittyaddon.features.Feature
import com.exkor.kittyaddon.init.NetworkLoop
import com.exkor.kittyaddon.skyblock.Prices
import com.exkor.kittyaddon.utils.items.ItemUtils.skyblockId
import com.exkor.kittyaddon.utils.location.LocationUtils
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack

/** What an item is worth, on its tooltip: bazaar prices or the lowest BIN, the NPC sell price, and the stack total. */
object ItemPrices: Feature("Shows bazaar, lowest BIN and NPC prices on item tooltips.") {
    private val bazaar by ToggleSetting("Bazaar", true).withDescription("Instant sell and instant buy prices for bazaar items.")
    private val lowestBin by ToggleSetting("Lowest BIN", true).withDescription("The cheapest Buy It Now auction for items not on the bazaar.")
    private val npc by ToggleSetting("NPC Sell", false).withDescription("What an NPC pays for it.")
    private val stackTotal by ToggleSetting("Stack Total", true).withDescription("Also the price of the whole stack.")

    private val PET_TIERS = listOf("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC")

    override fun init() {
        register<ContainerEvent.Render.Tooltip> {
            if (! LocationUtils.inSkyblock) return@register
            event.lore.addAll(lines(event.stack))
        }
    }

    private fun lines(stack: ItemStack): List<Component> {
        val id = stack.skyblockId.takeUnless { it.isEmpty() } ?: return emptyList()
        val count = stack.count
        val out = mutableListOf<Component>()
        fun price(label: String, each: Double) {
            val total = if (stackTotal.value && count > 1) " §8(§6${Prices.formatCoins(each * count)} §8for $count)" else ""
            out += Component.literal("§7$label: §6${Prices.formatCoins(each)}$total")
        }

        val product = Prices.bazaar(id)
        if (product != null) {
            if (bazaar.value) {
                if (product.sell > 0) price("Bazaar sell", product.sell)
                if (product.buy > 0) price("Bazaar buy", product.buy)
            }
        } else if (lowestBin.value) {
            Prices.lowestBin(binId(id))?.let { price("Lowest BIN", it) }
        }
        if (npc.value) NetworkLoop.getNpcSellPrice(id)?.takeIf { it > 0 }?.let { price("NPC sell", it.toDouble()) }
        return out
    }

    /** Lowest BIN feeds use NEU ids: pets as "GOLDEN_DRAGON;4", books as "SMITE;6". */
    fun binId(id: String): String {
        if (id.startsWith("PET-")) {
            val tier = PET_TIERS.indexOf(id.substringAfterLast('-'))
            if (tier >= 0) return id.removePrefix("PET-").substringBeforeLast('-') + ";" + tier
        }
        return NetworkLoop.toLowestBinId(id)
    }
}
