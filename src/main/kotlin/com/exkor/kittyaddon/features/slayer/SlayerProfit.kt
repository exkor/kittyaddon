package com.exkor.kittyaddon.features.slayer

import com.exkor.kittyaddon.features.ConfigValue
import com.exkor.kittyaddon.features.FmConfig
import com.exkor.kittyaddon.features.mining.MiningHuds
import com.exkor.kittyaddon.skyblock.ItemValue
import com.exkor.kittyaddon.skyblock.Prices
import com.exkor.kittyaddon.skyblock.Slayer

object SlayerProfitSettings {
    @ConfigValue @JvmField var slayerProfit: Boolean = false
    @ConfigValue @JvmField var slayerProfitPerHour: Boolean = true
    @ConfigValue @JvmField var slayerProfitShowDrops: Boolean = true
    @ConfigValue @JvmField var slayerProfitHudX: Int = 5
    @ConfigValue @JvmField var slayerProfitHudY: Int = 200
    @ConfigValue @JvmField var slayerProfitHudScale: Double = 1.0
    // All-time totals
    @ConfigValue @JvmField var slayerTotalKills: Int = 0
    @ConfigValue @JvmField var slayerTotalSpent: Long = 0
    @ConfigValue @JvmField var slayerTotalDrops: Double = 0.0
}

/**
 * Slayer profit for this session: bosses killed, coins spent starting quests (by tier), and what the rare drops
 * announced in chat are worth at current prices. The HUD shows while a slayer quest is active; move it with Edit HUD.
 */
object SlayerProfit {
    private val S = SlayerProfitSettings
    /** Quest cost in coins by tier; the Rift's vampire slayer is paid in motes, so it costs no coins. */
    private val COST = mapOf("I" to 2_000L, "II" to 7_500L, "III" to 20_000L, "IV" to 50_000L, "V" to 100_000L)
    private const val MAX_DROPS_SHOWN = 5

    private var kills = 0
    private var spent = 0L
    private var dropValue = 0.0
    private var startMs = 0L
    private var lastKillMs = 0L
    private val drops = LinkedHashMap<String, Pair<Int, Double>>()

    @JvmStatic
    fun init() {
        FmConfig.register(SlayerProfitSettings)
        MiningHuds.reg("Slayer Profit", "slayer_profit", 150, 70,
            { S.slayerProfitHudX }, { S.slayerProfitHudX = it }, { S.slayerProfitHudY }, { S.slayerProfitHudY = it },
            { S.slayerProfitHudScale }, { S.slayerProfitHudScale = it },
            { S.slayerProfit && (Slayer.quest() != null || com.exkor.kittyaddon.features.HudEditor.isOpen()) && (kills > 0 || drops.isNotEmpty()) }, { S.slayerProfit }, ::lines)
    }

    /** A boss died ({@code bossTier} like "Revenant Horror IV"). */
    @JvmStatic
    fun onKill(bossTier: String) {
        if (!S.slayerProfit) return
        val now = System.currentTimeMillis()
        if (startMs == 0L) startMs = now
        lastKillMs = now
        val cost = if (bossTier.startsWith("Riftstalker")) 0L else COST[bossTier.substringAfterLast(' ')] ?: 0L
        kills++
        spent += cost
        S.slayerTotalKills++
        S.slayerTotalSpent += cost
    }

    /** A rare drop was announced; counted while you're on a slayer quest. */
    @JvmStatic
    fun onDrop(item: String, priceId: String?) {
        if (!S.slayerProfit || Slayer.quest() == null) return
        if (startMs == 0L) startMs = System.currentTimeMillis()
        val id = priceId ?: ItemValue.idOf(item)
        val price = id?.let { Prices.get(it) } ?: 0.0
        dropValue += price
        S.slayerTotalDrops += price
        val prev = drops[item]
        drops[item] = Pair((prev?.first ?: 0) + 1, (prev?.second ?: 0.0) + price)
    }

    @JvmStatic
    fun reset() {
        kills = 0; spent = 0; dropValue = 0.0; startMs = 0L; lastKillMs = 0L
        drops.clear()
    }

    private fun lines(): List<String> {
        val out = ArrayList<String>()
        out += "§d§lSlayer Profit"
        val profit = dropValue - spent
        out += "§7Bosses\t§f$kills"
        out += "§7Spent\t§c-${Prices.formatCoins(spent.toDouble())}"
        out += "§7Drops\t§a${Prices.formatCoins(dropValue)}"
        out += "§7Profit\t" + (if (profit >= 0) "§a" else "§c") + Prices.formatCoins(profit)
        val hours = (System.currentTimeMillis() - startMs) / 3_600_000.0
        if (S.slayerProfitPerHour && startMs > 0 && hours > 1.0 / 60) {
            out += "§7Per hour\t" + (if (profit >= 0) "§a" else "§c") + Prices.formatCoins(profit / hours)
            out += "§7Bosses/h\t§f" + "%.1f".format(kills / hours)
        }
        if (S.slayerProfitShowDrops) {
            for ((item, v) in drops.entries.sortedByDescending { it.value.second }.take(MAX_DROPS_SHOWN)) {
                out += "§8 ${v.first}x §f$item\t§6${Prices.formatCoins(v.second)}"
            }
        }
        return out
    }
}
