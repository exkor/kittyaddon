package com.exkor.kittyaddon.init

import com.exkor.kittyaddon.KittyClient.logger
import com.exkor.kittyaddon.init.types.ISelfInit
import com.exkor.kittyaddon.skyblock.Prices
import com.exkor.kittyaddon.utils.ChatUtils.removeFormatting
import com.exkor.kittyaddon.utils.ThreadUtils
import com.exkor.kittyaddon.utils.network.WebUtils
import com.exkor.kittyaddon.utils.network.data.ElectionData
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.util.concurrent.*

object NetworkLoop: ISelfInit {
    private const val ELECTION_URL = "https://api.hypixel.net/v2/resources/skyblock/election"
    private const val ITEMS_URL = "https://api.hypixel.net/v2/resources/skyblock/items"
    private const val BAZAAR_URL = "https://api.hypixel.net/v2/skyblock/bazaar"

    private val bazaarPrices = ConcurrentHashMap<String, BazaarPrice>()
    private val npcSellPrices = ConcurrentHashMap<String, Long>()

    @JvmField var electionData = ElectionData.empty
    @JvmField val nameToIdMap = ConcurrentHashMap<String, String>()
    /** Every SkyBlock item drawn as a head, with its skin (base64 texture value), sorted by id. */
    @JvmField @Volatile var skulls: List<Skull> = emptyList()

    fun getNpcSellPrice(itemId: String) = npcSellPrices[itemId]
    // Lowest BINs come from the shared price feed (lb.tricked.pro / sky.coflnet.com)
    fun getLowestBin(itemId: String) = (Prices.lowestBin(itemId) ?: Prices.lowestBin(toLowestBinId(itemId)))?.toLong()
    fun getBazaarPrice(itemId: String) = bazaarPrices[itemId]
    fun getPrice(itemId: String) = bazaarPrices[itemId]?.sell ?: getLowestBin(itemId)

    fun toLowestBinId(itemId: String): String {
        if (! itemId.startsWith("ENCHANTMENT_")) return itemId
        val levelSeparator = itemId.lastIndexOf('_')
        if (levelSeparator < "ENCHANTMENT_".length || levelSeparator == itemId.lastIndex) return itemId
        val level = itemId.substring(levelSeparator + 1)
        if (level.toIntOrNull() == null) return itemId
        return "${itemId.substring("ENCHANTMENT_".length, levelSeparator)};$level"
    }

    override fun init() = ThreadUtils.loop(TimeUnit.MINUTES.toMillis(10)) {
        coroutineScope {
            val jobs = listOf(
                async { updateElectionData() },
                async { updateBazaarPrices() },
                async { updateSkyblockItems() }
            )

            jobs.awaitAll()
        }
    }

    private suspend fun updateElectionData() = runCatching {
        val data = WebUtils.getAs<JsonObject>(ELECTION_URL).getOrThrow()
        val mayor = data["mayor"]?.jsonObject ?: return@runCatching
        val minister = mayor["minister"]?.jsonObject
        val perks = mayor["perks"]?.jsonArray?.mapNotNull { element ->
            val obj = element.jsonObject
            val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val desc = obj["description"]?.jsonPrimitive?.content?.removeFormatting() ?: return@mapNotNull null
            ElectionData.Perk(name, desc)
        } ?: return@runCatching

        electionData = ElectionData(
            ElectionData.Mayor(mayor["name"]?.jsonPrimitive?.content.orEmpty(), perks),
            ElectionData.Minister(
                minister?.get("name")?.jsonPrimitive?.content.orEmpty(),
                ElectionData.Perk(
                    minister?.get("perk")?.jsonObject?.get("name")?.jsonPrimitive?.content.orEmpty(),
                    minister?.get("perk")?.jsonObject?.get("description")?.jsonPrimitive?.content?.removeFormatting().orEmpty()
                )
            )
        )
    }.onFailure { logError("election data", it) }

    private suspend fun updateBazaarPrices() = runCatching {
        WebUtils.getAs<JsonObject>(BAZAAR_URL).getOrThrow()["products"]?.jsonObject?.forEach { (key, element) ->
            val product = element.jsonObject
            val productId = product["product_id"]?.jsonPrimitive?.content ?: key
            val sellPrice = product["buy_summary"]?.jsonArray?.getOrNull(0)?.jsonObject?.get("pricePerUnit")?.jsonPrimitive?.doubleOrNull?.toLong() ?: 0L
            val buyPrice = product["sell_summary"]?.jsonArray?.getOrNull(0)?.jsonObject?.get("pricePerUnit")?.jsonPrimitive?.doubleOrNull?.toLong() ?: 0L

            bazaarPrices[productId] = BazaarPrice(buyPrice, sellPrice)
        }

    }.onFailure { logError("bazaar prices", it) }

    private suspend fun updateSkyblockItems() = runCatching {
        val data = WebUtils.getAs<JsonObject>(ITEMS_URL).getOrThrow()
        val itemsArray = data["items"]?.jsonArray ?: return@runCatching
        val heads = ArrayList<Skull>()
        val seen = HashSet<String>()
        for (element in itemsArray) {
            val item = element.jsonObject
            val id = item["id"]?.jsonPrimitive?.content ?: continue
            val name = item["name"]?.jsonPrimitive?.content ?: continue
            val npcPrice = item["npc_sell_price"]?.jsonPrimitive?.longOrNull

            nameToIdMap[name] = id
            npcPrice?.let { npcSellPrices[id.replace(':', '-')] = it }
            val skin = item["skin"]?.jsonObject?.get("value")?.jsonPrimitive?.contentOrNull
            if (skin != null && seen.add(skin)) heads += Skull(name.removeFormatting(), id, skin, item["category"]?.jsonPrimitive?.contentOrNull ?: "")
        }
        if (heads.isNotEmpty()) skulls = heads.sortedBy { it.id }
    }.onFailure { logError("Skyblock items", it) }

    private fun logError(context: String, throwable: Throwable) {
        logger.error("Error fetching $context", throwable)
    }

    data class BazaarPrice(val buy: Long, val sell: Long)
    /** A SkyBlock head item; [category] is Hypixel's, e.g. COSMETIC for skins and HELMET for helmets. */
    data class Skull(val name: String, val id: String, val texture: String, val category: String)
}