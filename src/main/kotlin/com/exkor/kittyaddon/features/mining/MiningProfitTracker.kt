package com.exkor.kittyaddon.features.mining

import com.google.gson.GsonBuilder
import com.mojang.brigadier.arguments.StringArgumentType
import com.exkor.kittyaddon.features.HudEditor
import com.exkor.kittyaddon.features.CroesusPrices
import com.exkor.kittyaddon.features.KittyMsg
import com.exkor.kittyaddon.features.Events
import com.exkor.kittyaddon.features.ItemsDb
import com.exkor.kittyaddon.features.ItemUtil
import com.exkor.kittyaddon.skyblock.Prices
import com.exkor.kittyaddon.utils.GuiUtils
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.resources.Identifier
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import com.exkor.kittyaddon.features.mining.MiningSettings as S

// Mining profit tracker: chat loot blocks, sacks, inventory and chat drops; Skysoft-style uptime (no pause when tabbed out),
// costs, hidden items / custom prices, in-inventory controls, Mining Fiesta stats, rate graph and session history
object MiningProfitTracker {

    enum class Cat(val display: String, val color: String, val short: String) {
        CORPSES("Corpses", "§b", "Corpse"), MINING("Mining", "§a", "Mined"), FOSSIL("Fossil Excavator", "§6", "Fossil"),
        NUCLEUS("Nucleus Runs", "§5", "Nucleus"), CHEST("Powder Chests", "§e", "Chest");
        companion object { fun of(s: String) = entries.firstOrNull { it.display == s } }
    }

    val CATEGORIES = arrayOf("Combined") + Cat.entries.map { it.display }
    val SORTS = arrayOf("Most Profit", "Least Profit", "Category")
    val MODES = arrayOf("Session", "Today", "Total", "Fiesta", "History")
    val PRICE_SOURCES = arrayOf("Instant Sell", "Sell Order")

    class Tracker {
        var items: MutableMap<String, Long> = LinkedHashMap()  // "CAT|Item Name" -> count
        var counts: MutableMap<String, Long> = LinkedHashMap() // runs/corpses/chests
        var costs: MutableMap<String, Long> = LinkedHashMap()  // "CAT|Cost Name" -> times paid
        var timeMs = 0L
        var samples: MutableList<Double> = ArrayList()         // session profit at each minute of uptime (rate graph)
    }
    class SessionLog(var endedAt: Long = 0L, var timeMs: Long = 0L, var profit: Double = 0.0)
    private class Persisted {
        var session = Tracker(); var today = Tracker(); var todayDay = 0L; var total = Tracker()
        var fiesta = Tracker()                                  // everything earned while a Mining Fiesta was on
        var history: MutableList<SessionLog> = ArrayList()
        var hidden: MutableSet<String> = LinkedHashSet()
        var prices: MutableMap<String, Double> = LinkedHashMap()
    }

    private const val FILE_PATH = "config/kittyaddon/mining_profit.json"
    private val GSON = GsonBuilder().setPrettyPrinting().create()
    private var data = Persisted()
    private var dirty = false
    private var lastSaveMs = 0L
    var version = 0; private set

    private val CORPSE = Regex("""^\s*(LAPIS|UMBER|TUNGSTEN|VANGUARD) CORPSE LOOT!""")
    private val CORPSE_KEY = mapOf("UMBER" to "Umber Key", "TUNGSTEN" to "Tungsten Key", "VANGUARD" to "Skeleton Key")
    private val BAR = Regex("""^▬{20,}$""")
    private val ITEM = Regex("""^\s{2,}[☠✦+]?\s*(.+?)(?:\s+x([\d,]+))?\s*$""")
    private val SACK_LINE = Regex("""([+-])([\d,]+) ([^(\n]+)""")
    private val SKIP = setOf("REWARDS", "LOOT", "CHEST LOCKPICKED", "LOOT CHEST COLLECTED")
    private val PRISTINE = Regex("""^PRISTINE! You found (.+?) x([\d,]+)!$""")
    private val COMPACT = Regex("""^COMPACT! You found an? (.+?)!$""")
    private val GFS = Regex("""^Moved ([\d,]+) (.+?) from your Sacks to your inventory\.?$""")
    private val STASH = Regex("""(?i)(picked up|claimed|withdrew) .*from your (item |material )?stash""")
    private val FIXED_COST = mapOf("Fiesta Flask" to 2_500_000.0)

    private var lootCat: Cat? = null
    private var lootEndMs = 0L
    private var lastCat: Cat? = null
    private var lastLootMs = 0L
    private var lastActivityMs = 0L
    private var lastTickMs = 0L
    // Uptime counted since the last activity; taken back off if the timer pauses before more activity (Skysoft)
    // Per tracker object, so a reset (a new Tracker) never has someone else's idle time taken off it
    private val unconfirmed = java.util.IdentityHashMap<Tracker, Long>()
    private var scroll = 0
    private var showHidden = false
    private val lastGain = HashMap<String, Long>()

    fun init() {
        load()
        S.miningProfitPriceMode = when (S.miningProfitPriceMode) { "Sell Offer" -> "Sell Order"; "Insta Sell" -> "Instant Sell"; else -> S.miningProfitPriceMode }
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        ClientLifecycleEvents.CLIENT_STOPPING.register { save(true) }
        Events.ON_WORLD_CHANGE.register { save(true); lootCat = null; lootPending.clear(); powderSeen.clear(); invBase = null; false }
        Events.ON_GAME_MESSAGE.register { text ->
            if (S.miningProfit && Mining.inMiningIsland()) onChat(text)
            false
        }
        Mining.breakListeners += Mining.BreakListener { _, _, _ -> if (S.miningProfit) markActivity(System.currentTimeMillis()) }
        ClientCommandRegistrationCallback.EVENT.register { d, _ ->
            d.register(ClientCommands.literal("kittyaddon").then(ClientCommands.literal("miningprice")
                .then(ClientCommands.argument("args", StringArgumentType.greedyString())
                    .executes { c -> priceCommand(StringArgumentType.getString(c, "args")); 1 })))
        }

        HudEditor.register("Mining Profit", { S.miningProfitHudX }, { S.miningProfitHudX = it },
            { S.miningProfitHudY }, { S.miningProfitHudY = it }, 180, 120, { S.miningProfitHudScale }, { S.miningProfitHudScale = it },
            { S.miningProfit })
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("kittyaddon", "mining_profit")) { ctx, _ ->
            val mc = Minecraft.getInstance()
            if (!HudEditor.isOpen() && mc.gui.screen() !is InventoryScreen && shown())
                MiningHuds.draw(ctx, lines(), S.miningProfitHudX, S.miningProfitHudY, S.miningProfitHudScale)
        }
        // In the inventory the HUD stays up, scrolls with the mouse wheel and its rows/controls are clickable
        ScreenEvents.AFTER_INIT.register(ScreenEvents.AfterInit { _, screen, _, _ ->
            if (screen !is InventoryScreen) return@AfterInit
            ScreenEvents.afterExtract(screen).register(ScreenEvents.AfterExtract { _, ctx, mx, my, _ ->
                if (!shown()) return@AfterExtract
                val l = view(true).lines
                val sc = S.miningProfitHudScale
                MiningHuds.draw(ctx, l, S.miningProfitHudX, S.miningProfitHudY, sc)
                if (S.miningProfitMode in setOf("Session", "Today", "Fiesta"))
                    com.exkor.kittyaddon.features.other.TrackerResetButton.draw(ctx, "mining", S.miningProfitHudX, S.miningProfitHudY + (l.size * 10 * sc).toInt() + 2, sc, mx, my) {
                        when (S.miningProfitMode) { "Today" -> resetToday(); "Fiesta" -> resetFiesta(); else -> resetSession() }
                    }
            })
            ScreenMouseEvents.allowMouseScroll(screen).register(ScreenMouseEvents.AllowMouseScroll { _, mx, my, _, v ->
                !(shown() && over(mx, my) && scrollBy(if (v > 0) -1 else 1))
            })
            ScreenMouseEvents.allowMouseClick(screen).register(ScreenMouseEvents.AllowMouseClick { _, click ->
                if (!shown()) return@AllowMouseClick true
                val act = actAt(click.x(), click.y()) ?: return@AllowMouseClick true
                // A plain left-click on an item row does nothing, so it falls through to whatever slot is underneath
                if (act is Act.Item && click.button() == 0 && !Minecraft.getInstance().hasShiftDown()) return@AllowMouseClick true
                onAct(act, click.button())
                false
            })
        })
    }

    private fun shown() = S.miningProfit && Mining.inMiningIsland()

    private fun over(mx: Double, my: Double): Boolean {
        val sc = S.miningProfitHudScale
        val lx = (mx - S.miningProfitHudX) / sc; val ly = (my - S.miningProfitHudY) / sc
        return lx in 0.0..220.0 && ly >= 0 && ly <= (S.miningProfitLines + 4) * 10
    }

    private fun scrollBy(d: Int): Boolean { scroll = (scroll + d).coerceAtLeast(0); version++; return true }

    // ---- parsing ----

    private fun onChat(text: Component) {
        val s = Mining.strip(text.string)
        val now = System.currentTimeMillis()
        if (s.startsWith("[Sacks]")) { onSacks(text, now); return }
        val t = s.trim()
        GFS.find(t)?.let { suppress(key(it.groupValues[2]), num(it.groupValues[1]), 60_000); return }
        if (STASH.containsMatchIn(t)) { ignoreGainsUntil = now + 3000; return }
        PRISTINE.find(t)?.let { chatDrop(it.groupValues[1], num(it.groupValues[2]), now); return }
        COMPACT.find(t)?.let { chatDrop(it.groupValues[1], 1, now); return }
        CORPSE.find(s)?.let { m ->
            val type = m.groupValues[1]
            CORPSE_KEY[type]?.let { addCost(Cat.CORPSES, it) }
            startLoot(Cat.CORPSES, "Corpses", type.lowercase().replaceFirstChar(Char::uppercase) + " Corpses"); return
        }
        when {
            s.contains("EXCAVATION COMPLETE") -> { addCost(Cat.FOSSIL, "Suspicious Scrap"); startLoot(Cat.FOSSIL, "Excavations", null); return }
            s.contains("CRYSTAL NUCLEUS LOOT BUNDLE") -> { startLoot(Cat.NUCLEUS, "Nucleus Runs", null); return }
            t == "CHEST LOCKPICKED" -> { startLoot(Cat.CHEST, "Powder Chests", null); return }
        }
        val cat = lootCat ?: return
        if (now > lootEndMs || BAR.matches(t)) { endLoot(); return }
        val m = ITEM.find(s) ?: return
        val name = m.groupValues[1].trim()
        if (name.isEmpty() || name in SKIP || name.endsWith("!") || name.endsWith(":")) return
        val n = m.groupValues[2].replace(",", "").toLongOrNull() ?: 1L
        if (!trackable(name) || name.endsWith("Powder")) return
        add(cat, name, n)
        lootPending.getOrPut(norm(name)) { ArrayList() } += longArrayOf(n, now)
    }

    private fun num(s: String) = s.replace(",", "").toLongOrNull() ?: 1L

    // PRISTINE!/COMPACT! drops: counted from chat, then not again when they land in sacks/inventory
    private fun chatDrop(name: String, n: Long, now: Long) {
        if (!trackable(name)) return
        add(Cat.MINING, name, n)
        lootPending.getOrPut(norm(name)) { ArrayList() } += longArrayOf(n, now)
    }

    // Items already counted (loot blocks, chat drops) that will reappear in sacks/inventory; deducted so they aren't counted twice
    private val lootPending = HashMap<String, MutableList<LongArray>>()
    private fun norm(name: String) = key(name).lowercase()

    private fun consumePending(item: String, n: Long, now: Long): Long {
        val q = lootPending[norm(item)] ?: return n
        q.removeAll { now - it[1] > 90_000 }
        var left = n
        val it = q.iterator()
        while (left > 0 && it.hasNext()) {
            val e = it.next()
            val take = minOf(left, e[0]); left -= take; e[0] -= take
            if (e[0] <= 0) it.remove()
        }
        return left
    }

    // Gains to ignore for a while: /gfs withdrawals, items you dropped and picked back up, inventory put into sacks
    private val gainSuppress = HashMap<String, LongArray>()  // key -> [amount, expiresAt]

    private fun suppress(k: String, n: Long, ms: Long) {
        val now = System.currentTimeMillis()
        val cur = gainSuppress[k]?.takeIf { it[1] > now }
        gainSuppress[k] = longArrayOf((cur?.get(0) ?: 0L) + n, now + ms)
    }

    private fun takeSuppressed(k: String, n: Long): Long {
        val e = gainSuppress[k] ?: return n
        if (e[1] <= System.currentTimeMillis()) { gainSuppress.remove(k); return n }
        val take = minOf(n, e[0]); e[0] -= take
        if (e[0] <= 0) gainSuppress.remove(k)
        return n - take
    }

    private fun trackable(name: String) = name.endsWith("Powder") || name.startsWith("Enchanted Book") || idOf(name) != null

    private val GEM = Regex("""(Rough|Flawed|Fine|Flawless|Perfect) (\w+) Gemstone$""")

    // Sack names carry a symbol prefix (e.g. "☘ Rough Jade Gemstone"), so build gem ids directly
    private fun idOf(name: String): String? =
        GEM.find(name)?.let { "${it.groupValues[1].uppercase()}_${it.groupValues[2].uppercase()}_GEM" } ?: ItemsDb.idFor(name) ?: ItemsDb.idFor(key(name))

    // Item names without the leading gem/rarity symbol, used for storage, hiding and custom prices
    private fun key(name: String) = name.trimStart { !it.isLetterOrDigit() }.trim()

    private fun startLoot(cat: Cat, countKey: String, sub: String?) {
        endLoot()
        lootCat = cat; lootEndMs = System.currentTimeMillis() + 3000
        count(countKey); sub?.let { count(it) }
    }

    private fun endLoot() {
        lootCat?.let { lastCat = it; lastLootMs = System.currentTimeMillis() }
        lootCat = null
    }

    // Sack hover lists items; attributed to the loot just collected, otherwise plain mining
    private fun onSacks(text: Component, now: Long) {
        val hovers = LinkedHashSet<String>()
        fun walk(c: Component) {
            (c.style.hoverEvent as? HoverEvent.ShowText)?.let { hovers += Mining.strip(it.value().string) }
            c.siblings.forEach(::walk)
        }
        walk(text)
        val gains = LinkedHashMap<String, Long>()
        for (m in SACK_LINE.findAll(hovers.joinToString("\n"))) {
            if (m.groupValues[1] != "+") continue
            val n = m.groupValues[2].replace(",", "").toLongOrNull() ?: continue
            val item = key(m.groupValues[3])
            if (item.endsWith("Powder")) continue
            gains[item] = (gains[item] ?: 0L) + n
        }
        // Loot blocks already list their items; sacks only add what wasn't in a recent loot block
        for ((item, n) in gains) {
            var rest = takeSuppressed(item, n)
            if (rest > 0) rest = consumePending(item, rest, now)
            if (rest > 0) add(Cat.MINING, item, rest)
        }
    }

    // ---- inventory (Skysoft-style: diff the inventory, ignore anything done inside a container) ----

    private val ORES = setOf(
        "COBBLESTONE", "ENCHANTED_COBBLESTONE", "COAL", "ENCHANTED_COAL", "ENCHANTED_COAL_BLOCK", "IRON_INGOT", "ENCHANTED_IRON",
        "ENCHANTED_IRON_BLOCK", "GOLD_INGOT", "ENCHANTED_GOLD", "ENCHANTED_GOLD_BLOCK", "INK_SACK-4", "ENCHANTED_LAPIS_LAZULI",
        "ENCHANTED_LAPIS_LAZULI_BLOCK", "REDSTONE", "ENCHANTED_REDSTONE", "ENCHANTED_REDSTONE_BLOCK", "EMERALD", "ENCHANTED_EMERALD",
        "ENCHANTED_EMERALD_BLOCK", "DIAMOND", "ENCHANTED_DIAMOND", "ENCHANTED_DIAMOND_BLOCK", "OBSIDIAN", "ENCHANTED_OBSIDIAN", "ICE",
        "ENCHANTED_ICE", "ENCHANTED_PACKED_ICE", "HARD_STONE", "ENCHANTED_HARD_STONE", "CONCENTRATED_STONE", "MITHRIL_ORE",
        "ENCHANTED_MITHRIL", "REFINED_MITHRIL", "TITANIUM_ORE", "ENCHANTED_TITANIUM", "REFINED_TITANIUM", "GLACITE", "ENCHANTED_GLACITE",
        "UMBER", "ENCHANTED_UMBER", "TUNGSTEN", "ENCHANTED_TUNGSTEN", "STARFALL",
    )
    private val GEM_ID = Regex("""^(ROUGH|FLAWED|FINE|FLAWLESS|PERFECT)_[A-Z]+_GEM$""")
    private val GEM_TIERS = listOf("ROUGH", "FLAWED", "FINE", "FLAWLESS", "PERFECT")
    // Compacted item -> what it's made from
    private val COMPACTED_FROM = mapOf(
        "ENCHANTED_COBBLESTONE" to "COBBLESTONE", "ENCHANTED_COAL" to "COAL", "ENCHANTED_COAL_BLOCK" to "ENCHANTED_COAL",
        "ENCHANTED_IRON" to "IRON_INGOT", "ENCHANTED_IRON_BLOCK" to "ENCHANTED_IRON", "ENCHANTED_GOLD" to "GOLD_INGOT",
        "ENCHANTED_GOLD_BLOCK" to "ENCHANTED_GOLD", "ENCHANTED_LAPIS_LAZULI" to "INK_SACK-4",
        "ENCHANTED_LAPIS_LAZULI_BLOCK" to "ENCHANTED_LAPIS_LAZULI", "ENCHANTED_REDSTONE" to "REDSTONE",
        "ENCHANTED_REDSTONE_BLOCK" to "ENCHANTED_REDSTONE", "ENCHANTED_EMERALD" to "EMERALD", "ENCHANTED_EMERALD_BLOCK" to "ENCHANTED_EMERALD",
        "ENCHANTED_DIAMOND" to "DIAMOND", "ENCHANTED_DIAMOND_BLOCK" to "ENCHANTED_DIAMOND", "ENCHANTED_OBSIDIAN" to "OBSIDIAN",
        "ENCHANTED_ICE" to "ICE", "ENCHANTED_PACKED_ICE" to "ENCHANTED_ICE", "ENCHANTED_HARD_STONE" to "HARD_STONE",
        "CONCENTRATED_STONE" to "ENCHANTED_HARD_STONE", "ENCHANTED_MITHRIL" to "MITHRIL_ORE", "REFINED_MITHRIL" to "ENCHANTED_MITHRIL",
        "ENCHANTED_TITANIUM" to "TITANIUM_ORE", "REFINED_TITANIUM" to "ENCHANTED_TITANIUM", "ENCHANTED_GLACITE" to "GLACITE",
        "ENCHANTED_UMBER" to "UMBER", "ENCHANTED_TUNGSTEN" to "TUNGSTEN",
    )

    private fun inCatalog(id: String) = id in ORES || GEM_ID.matches(id)

    private fun compactedFrom(id: String): String? {
        COMPACTED_FROM[id]?.let { return it }
        if (!GEM_ID.matches(id)) return null
        val tier = id.substringBefore('_')
        val i = GEM_TIERS.indexOf(tier)
        return if (i > 0) GEM_TIERS[i - 1] + id.removePrefix(tier) else null
    }

    private fun normId(id: String) = id.replace(':', '-')

    // Compaction in one inventory check: the compacted item appears as its input disappears. Only the part of the
    // input that was counted as mined loot (and is still held) is taken back off; the output counts in the same share,
    // so compacting /gfs'd or corpse items neither subtracts other loot nor adds new profit
    private fun uncompact(gains: MutableMap<String, Long>, losses: MutableMap<String, Long>) {
        for (name in gains.keys.toList()) {
            val input = compactedFrom(idByName[name] ?: continue) ?: continue
            val inName = losses.keys.firstOrNull { idByName[it] == input } ?: continue
            val used = losses.remove(inName) ?: continue
            val loot = minOf(used, countedHeld[inName] ?: 0L)
            if (loot > 0) { uncount(inName, loot); countedHeld[inName] = (countedHeld[inName] ?: 0L) - loot }
            val keep = (gains[name] ?: 0L) * loot / used
            if (keep > 0) gains[name] = keep else gains.remove(name)
        }
    }

    private var invBase: Map<String, Long>? = null
    private val idByName = HashMap<String, String>()
    // How much of each held item was counted as mined from the inventory (what compaction may take back)
    private val countedHeld = HashMap<String, Long>()
    private var dropKeyMs = 0L
    private var lastMenuMs = 0L
    private var ignoreGainsUntil = 0L

    // Whole inventory plus the cursor stack and the 2x2 crafting grid, so moving items around in it isn't a gain or loss
    private fun invSnapshot(mc: Minecraft): Map<String, Long> {
        val p = mc.player ?: return emptyMap()
        val out = HashMap<String, Long>()
        val stacks = (0 until p.inventory.containerSize).map { p.inventory.getItem(it) } +
            p.containerMenu.carried + (1..4).map { p.inventoryMenu.getSlot(it).item }
        for (st in stacks) {
            if (st.isEmpty) continue
            val name = key(Mining.strip(st.hoverName.string))
            val id = ItemUtil.getId(st)?.takeIf { it.isNotEmpty() }?.let(::normId) ?: idOf(name)?.let(::normId) ?: continue
            if (!inCatalog(id)) continue
            idByName[name] = id
            out[name] = (out[name] ?: 0L) + st.count
        }
        return out
    }

    private fun checkInventory(mc: Minecraft, now: Long) {
        if (!S.miningProfit || !S.miningProfitInventory || !Mining.inMiningIsland() || mc.player == null) {
            invBase = null; countedHeld.clear(); return
        }
        val snap = invSnapshot(mc)
        val base = invBase
        invBase = snap
        if (base != null) diff(mc, base, snap, now)
        // Whatever left the inventory (sold, stored, compacted, dropped) is no longer held loot
        countedHeld.keys.retainAll(snap.keys)
        for (k in countedHeld.keys) countedHeld[k] = minOf(countedHeld[k] ?: 0L, snap[k] ?: 0L)
    }

    private fun diff(mc: Minecraft, base: Map<String, Long>, snap: Map<String, Long>, now: Long) {
        val gains = LinkedHashMap<String, Long>(); val losses = HashMap<String, Long>()
        for (k in snap.keys + base.keys) {
            val d = (snap[k] ?: 0L) - (base[k] ?: 0L)
            if (d > 0) gains[k] = d else if (d < 0) losses[k] = -d
        }
        if (gains.isEmpty() && losses.isEmpty()) return
        val screen = mc.gui.screen()
        // Other menus (bazaar, trades, NPCs, chests): nothing in them is mining loot; items put into sacks show up in [Sacks]
        if (screen is AbstractContainerScreen<*> && screen !is InventoryScreen) {
            if (screen.title.string.contains("Sack", true)) for ((k, n) in losses) suppress(k, n, 60_000)
            return
        }
        // Bought/traded items can land just after the menu closes, and /pickupstash adds items with no menu at all
        if (now - lastMenuMs < 3000 || now < ignoreGainsUntil) return
        uncompact(gains, losses)
        // Thrown out (Q, or Ctrl+Q/dragging out of your inventory screen): picking it back up isn't new loot
        if (screen is InventoryScreen || now - dropKeyMs < 1500) for ((k, n) in losses) suppress(k, n, 10_000)
        for ((name, n) in gains) {
            var left = takeSuppressed(name, n)
            if (left > 0) left = consumePending(name, left, now)
            if (left > 0) { add(Cat.MINING, name, left); countedHeld[name] = (countedHeld[name] ?: 0L) + left }
        }
    }

    // ---- recording ----

    private fun add(cat: Cat, name: String, n: Long) {
        val k = cat.name + "|" + key(name)
        for (t in trackers()) t.items[k] = (t.items[k] ?: 0L) + n
        val now = System.currentTimeMillis()
        lastGain[key(name)] = now
        markActivity(now)
        changed()
    }

    private fun uncount(name: String, n: Long) {
        val k = Cat.MINING.name + "|" + key(name)
        for (t in trackers()) {
            val left = (t.items[k] ?: continue) - n
            if (left > 0) t.items[k] = left else t.items.remove(k)
        }
        changed()
    }

    private fun count(k: String) {
        for (t in trackers()) t.counts[k] = (t.counts[k] ?: 0L) + 1
        markActivity(System.currentTimeMillis())
        changed()
    }

    private fun addCost(cat: Cat, name: String) {
        val k = cat.name + "|" + name
        for (t in trackers()) t.costs[k] = (t.costs[k] ?: 0L) + 1
        changed()
    }

    // Fiesta Flask timer saw one consumed
    fun onFiestaFlask() { if (S.miningProfit) addCost(Cat.MINING, "Fiesta Flask") }

    private fun trackers(): List<Tracker> {
        rollToday()
        return if (Mining.fiestaActive) listOf(data.session, data.today, data.total, data.fiesta) else listOf(data.session, data.today, data.total)
    }

    private fun rollToday() {
        val day = java.time.LocalDate.now().toEpochDay()
        if (data.todayDay == day) return
        data.todayDay = day; data.today = Tracker(); changed()
    }

    private val POWDER = Regex("""^(Mithril|Gemstone|Glacite): ([\d,]+)$""")
    private val POWDER_COLOR = mapOf("Glacite Powder" to "§b", "Mithril Powder" to "§2", "Gemstone Powder" to "§d")
    private val powderSeen = HashMap<String, Long>()
    private var tickN = 0

    // Powder from the tab's Powders widget: gains since last read, credited to the loot just opened
    private fun readPowder(now: Long) {
        for (l in Mining.tabWidget("Powders:")) {
            val m = POWDER.find(l) ?: continue
            val v = m.groupValues[2].replace(",", "").toLongOrNull() ?: continue
            val key = m.groupValues[1] + " Powder"
            val prev = powderSeen.put(key, v) ?: continue
            if (v <= prev) continue
            val cat = lootCat ?: lastCat?.takeIf { now - lastLootMs < 10_000 } ?: Cat.MINING
            add(cat, key, v - prev)
        }
    }

    private fun changed() { dirty = true; version++ }

    // ---- uptime (Skysoft's model, minus its pause when the game window loses focus) ----

    private fun pauseAfterMs(): Long? = if (S.miningProfitPauseIdle) S.miningProfitAfkSec.coerceIn(15, 900) * 1000L else null

    private fun timerActive(now: Long): Boolean {
        if (lastActivityMs == 0L) return false
        val pause = pauseAfterMs() ?: return true
        return now - lastActivityMs in 0..pause
    }

    private fun markActivity(now: Long) {
        if (timerActive(now)) unconfirmed.clear() else rewind()
        lastActivityMs = now
    }

    // Idle time before a pause never counts: drop what each tracker was given since the last activity
    private fun rewind() {
        if (unconfirmed.isEmpty()) return
        for ((t, ms) in unconfirmed) t.timeMs = (t.timeMs - ms).coerceAtLeast(0)
        unconfirmed.clear(); changed()
    }

    fun isPaused(): Boolean = !Mining.inMiningIsland() || !timerActive(System.currentTimeMillis())

    private fun tick(mc: Minecraft) {
        val now = System.currentTimeMillis()
        // Wall-clock time, no window-focus check: keeps counting while tabbed out
        val dt = if (lastTickMs > 0) (now - lastTickMs).coerceIn(0, 2000) else 0L
        lastTickMs = now
        if (!timerActive(now)) rewind()
        else if (S.miningProfit && Mining.inMiningIsland() && dt > 0) {
            val pause = pauseAfterMs() != null
            for (t in trackers()) {
                t.timeMs += dt
                if (pause) unconfirmed[t] = (unconfirmed[t] ?: 0L) + dt
            }
            dirty = true
        }
        sampleSession()
        if (mc.options.keyDrop.isDown) dropKeyMs = now
        mc.gui.screen().let { if (it is AbstractContainerScreen<*> && it !is InventoryScreen) lastMenuMs = now }
        if (lootCat != null && now > lootEndMs) endLoot()
        if (S.miningProfit && Mining.inMiningIsland()) {
            if (tickN % 20 == 0) readPowder(now)
            if (tickN % 10 == 0) checkInventory(mc, now)
        }
        tickN++
        save(false)
    }

    // One sample per minute of session uptime; trimmed again if a rewind takes the minute back
    private fun sampleSession() {
        val s = data.session
        val mins = (s.timeMs / 60_000).toInt()
        while (s.samples.size > mins) s.samples.removeAt(s.samples.lastIndex)
        if (s.samples.size < mins) s.samples.add(net(s, null))
    }

    // ---- values ----

    fun priceOf(name: String): Double {
        if (name.endsWith("Powder")) return 0.0
        data.prices[key(name)]?.let { return it }
        val id = idOf(name) ?: return 0.0
        // Bazaar price by the chosen source, else lowest BIN (Skysoft's fallback); bazaar uses INK_SACK:4 style ids
        for (bid in listOf(id, id.replace('-', ':'))) Prices.bazaar(bid)?.let { p ->
            val v = if (S.miningProfitPriceMode == "Sell Order") p.buy() else p.sell()
            if (v > 0) return v
        }
        return Prices.lowestBin(id) ?: CroesusPrices.price(id)
    }

    // What a cost item would take to buy (a custom price wins)
    fun costOf(name: String): Double {
        data.prices[key(name)]?.let { return it }
        FIXED_COST[name]?.let { return it }
        val id = idOf(name) ?: return 0.0
        return Prices.buy(id) ?: priceOf(name)
    }

    private fun hidden(name: String) = key(name) in data.hidden

    private fun itemValue(t: Tracker, only: Cat?): Double = t.items.entries.sumOf { (k, n) ->
        val name = k.substringAfter('|')
        if (name.endsWith("Powder") || hidden(name) || (only != null && !k.startsWith(only.name + "|"))) 0.0 else priceOf(name) * n
    }

    private fun costValue(t: Tracker, only: Cat?): Double = if (!S.miningProfitCosts) 0.0 else t.costs.entries.sumOf { (k, n) ->
        if (only != null && !k.startsWith(only.name + "|")) 0.0 else costOf(k.substringAfter('|')) * n
    }

    private fun net(t: Tracker, only: Cat?) = itemValue(t, only) - costValue(t, only)

    private val RARITY = mapOf(
        "COMMON" to "§f", "UNCOMMON" to "§a", "RARE" to "§9", "EPIC" to "§5", "LEGENDARY" to "§6",
        "MYTHIC" to "§d", "DIVINE" to "§b", "SPECIAL" to "§c", "VERY_SPECIAL" to "§c",
    )

    // Name colour from the item's Hypixel tier; null for powder/unknown items
    private fun rarityColor(name: String): String? {
        val id = idOf(name) ?: return null
        return RARITY[ItemsDb.get(id)?.get("tier")?.asString ?: "COMMON"]
    }

    // Achievement ledger reads: value of the total/session trackers and a counter
    fun profitOf(session: Boolean): Double = itemValue(if (session) data.session else data.total, null)
    fun totalItems(): Map<String, Long> = data.total.items.entries.associate { it.key.substringAfter('|') to it.value }
    fun totalCount(k: String): Long = data.total.counts[k] ?: 0L

    private fun tracker(): Tracker {
        rollToday()
        return when (S.miningProfitMode) { "Total" -> data.total; "Today" -> data.today; "Fiesta" -> data.fiesta; else -> data.session }
    }

    // ---- HUD ----

    private sealed class Act {
        class Item(val name: String) : Act()
        object Mode : Act()
        object Price : Act()
        object ShowHidden : Act()
    }
    private class View(val lines: List<String>, val acts: List<Act?>)
    private class Row(val cat: Cat, val name: String, val n: Long, val value: Double, val hidden: Boolean, val split: Map<Cat, Long> = emptyMap())

    private var cacheVer = -1; private var cacheAt = 0L; private var cacheInv = false; private var cache = View(emptyList(), emptyList())

    fun lines(): List<String> = view(false).lines

    private fun view(inv: Boolean): View {
        val now = System.currentTimeMillis()
        if (cacheVer == version && cacheInv == inv && now - cacheAt < 1000) return cache
        cacheVer = version; cacheAt = now; cacheInv = inv
        val out = ArrayList<String>(); val acts = ArrayList<Act?>()
        fun line(s: String, a: Act? = null) { out += s; acts += a }
        val fiesta = if (Mining.fiestaActive) " §d✦ Fiesta" else ""

        if (S.miningProfitMode == "History") {
            line("§e§lMining Profit §7(History)$fiesta")
            val s = data.session
            line("§eCurrent §f${uptime(s.timeMs)} ${money(net(s, null))} §7(${Mining.short(perHour(net(s, null), s))}/h)")
            if (data.history.isEmpty()) line("§7No past sessions yet §8(resetting a session saves it here)")
            val fmt = SimpleDateFormat("MMM d HH:mm")
            for (h in data.history.take(S.miningProfitLines.coerceIn(5, 25)))
                line("§7${fmt.format(Date(h.endedAt))} §f${uptime(h.timeMs)} ${money(h.profit)} §7(${Mining.short(if (h.timeMs > 0) h.profit * 3_600_000.0 / h.timeMs else 0.0)}/h)")
            if (inv) controls(::line)
            cache = View(out, acts)
            return cache
        }

        val t = tracker()
        val only = Cat.of(S.miningProfitCategory)
        var hiddenCount = 0
        var rows = t.items.mapNotNull { (k, n) ->
            val cat = runCatching { Cat.valueOf(k.substringBefore('|')) }.getOrNull() ?: return@mapNotNull null
            if (only != null && cat != only) return@mapNotNull null
            val name = key(k.substringAfter('|'))
            if (name.endsWith("Powder")) return@mapNotNull null
            val hid = hidden(name)
            Row(cat, name, n, if (hid) 0.0 else priceOf(name) * n, hid)
        }
        // Same item from several sources (or old entries saved with a symbol): one row, per-source counts after it
        rows = rows.groupBy { it.name }.map { (name, rs) ->
            if (rs.size == 1) rs[0]
            else Row(rs.maxBy { it.n }.cat, name, rs.sumOf { it.n }, rs.sumOf { it.value }, rs[0].hidden,
                rs.groupBy { it.cat }.toSortedMap().mapValues { e -> e.value.sumOf { it.n } }.takeIf { it.size > 1 } ?: emptyMap())
        }
        hiddenCount = rows.count { it.hidden }
        if (!(inv && showHidden)) rows = rows.filter { !it.hidden }
        rows = when (S.miningProfitSort) {
            "Least Profit" -> rows.sortedBy { it.value }
            "Category" -> rows.sortedWith(compareBy<Row> { it.cat.ordinal }.thenByDescending { it.value })
            else -> rows.sortedByDescending { it.value }
        }
        val max = S.miningProfitLines.coerceIn(5, 25)
        scroll = scroll.coerceIn(0, (rows.size - max).coerceAtLeast(0))
        line("§e§lMining Profit §7(${S.miningProfitCategory}, ${S.miningProfitMode})$fiesta")
        if (scroll > 0) line("§8  ▲ $scroll more")
        for (r in rows.drop(scroll).take(max)) {
            val v = if (r.value > 0) "§6${Mining.short(r.value)}" else ""
            val flash = S.miningProfitHighlight && now - (lastGain[r.name] ?: 0L) < 2000
            val nameCol = if (r.hidden) "§8§m" else rarityColor(r.name) ?: r.cat.color
            line("$v	§7| $nameCol${r.name}§r ${if (flash) "§a§l" else "§f"}${"%,d".format(r.n)}" +
                (if (r.split.isEmpty() || !S.miningProfitShowSources) "" else " §8(" + r.split.entries.joinToString(" ") { "${it.key.color}${it.key.short} §f${"%,d".format(it.value)}" } + "§8)"),
                Act.Item(r.name))
        }
        val below = rows.size - scroll - max
        if (below > 0) line("§8  ▼ $below more §7(scroll in inventory)")
        val counts = when (only) {
            Cat.CORPSES -> listOf("Corpses"); Cat.FOSSIL -> listOf("Excavations"); Cat.NUCLEUS -> listOf("Nucleus Runs")
            Cat.CHEST -> listOf("Powder Chests"); Cat.MINING -> emptyList()
            null -> listOf("Corpses", "Nucleus Runs", "Excavations", "Powder Chests")
        }
        for (c in counts) t.counts[c]?.let {
            val extra = if (only == null && c == "Corpses") " §7(§6${Mining.short(rows.filter { r -> r.cat == Cat.CORPSES }.sumOf { r -> r.value })}§7)" else ""
            line("§7$c §f${"%,d".format(it)}$extra")
        }
        if (S.miningProfitShowPowder) {
            val powder = HashMap<String, Long>()
            for ((k, n) in t.items) {
                val name = k.substringAfter('|')
                if (!name.endsWith("Powder")) continue
                if (only != null && !k.startsWith(only.name + "|")) continue
                powder[name] = (powder[name] ?: 0L) + n
            }
            for ((name, n) in powder.entries.sortedBy { it.key })
                line("${POWDER_COLOR[name] ?: "§7"}$name §f${"%,d".format(n)} §7(${Mining.short(perHour(n.toDouble(), t))}/h)")
        }
        val costs = costValue(t, only)
        if (costs > 0) {
            line("§7Costs: §c-${Mining.short(costs)}")
            if (inv) for ((k, n) in t.costs) if (only == null || k.startsWith(only.name + "|"))
                line("§8  ${k.substringAfter('|')} x$n §c-${Mining.short(costOf(k.substringAfter('|')) * n)}")
        }
        val profit = itemValue(t, only) - costs
        line("§7Total Profit: ${money(profit)}")
        line("§7Profit/h: ${money(perHour(profit, t))}")
        line("§7Uptime: §b${uptime(t.timeMs)}" + if (isPaused()) " §c(paused)" else "")
        if (S.miningProfitMode == "Session" && S.miningProfitRateGraph) graph(t)?.let { line(it) }
        if (inv) {
            if (hiddenCount > 0) line("§8$hiddenCount hidden §7[${if (showHidden) "hide them" else "show"}]", Act.ShowHidden)
            controls(::line)
            line("§8Right-click item: hide · Shift-click: set price")
        }
        cache = View(out, acts)
        return cache
    }

    private fun controls(line: (String, Act?) -> Unit) {
        line("§7Display Mode §a§l[${S.miningProfitMode}]", Act.Mode)
        line("§7Price Source §e§l[${S.miningProfitPriceMode}]", Act.Price)
    }

    // Profit per hour in 2-minute bars over the last hour of uptime
    private fun graph(t: Tracker): String? {
        val s = t.samples
        if (s.size < 4) return null
        val per = 2
        val bars = ArrayList<Double>()
        var end = s.size - 1
        while (end >= 0 && bars.size < 30) {
            val start = end - per
            bars.add(0, (s[end] - if (start >= 0) s[start] else 0.0) * 60.0 / per)
            end -= per
        }
        val peak = bars.max()
        if (peak <= 0) return null
        val chars = "▁▂▃▄▅▆▇█"
        return "§7Rate §a" + bars.joinToString("") { chars[((it / peak) * 7).toInt().coerceIn(0, 7)].toString() } + " §7peak §a${Mining.short(peak)}/h"
    }

    private fun money(v: Double) = (if (v >= 0) "§a" else "§c") + Mining.short(v)

    // No rate for the first minute: a single early drop would otherwise show billions per hour
    private fun perHour(v: Double, t: Tracker) = if (t.timeMs < 60_000) 0.0 else v * 3_600_000.0 / t.timeMs

    private fun uptime(ms: Long): String {
        val s = ms / 1000; val h = s / 3600; val m = s % 3600 / 60
        return (if (h > 0) "${h}h " else "") + (if (h > 0 || m > 0) "${m}m " else "") + "${s % 60}s"
    }

    // ---- in-inventory clicks ----

    private fun actAt(mx: Double, my: Double): Act? {
        val sc = S.miningProfitHudScale
        val lx = (mx - S.miningProfitHudX) / sc; val ly = (my - S.miningProfitHudY) / sc
        if (lx < 0 || lx > 240 || ly < 0) return null
        return view(true).acts.getOrNull((ly / 10).toInt())
    }

    private fun onAct(act: Act, button: Int) {
        val back = button == 1
        when (act) {
            is Act.Item -> when {
                button == 1 -> { if (!data.hidden.remove(act.name)) data.hidden += act.name }
                button == 0 && Minecraft.getInstance().hasShiftDown() ->
                    GuiUtils.setScreen(ChatScreen("/kittyaddon miningprice ${act.name} ", false))
            }
            Act.Mode -> S.miningProfitMode = cycle(MODES, S.miningProfitMode, back)
            Act.Price -> S.miningProfitPriceMode = cycle(PRICE_SOURCES, S.miningProfitPriceMode, back)
            Act.ShowHidden -> showHidden = !showHidden
        }
        changed()
    }

    private fun cycle(opts: Array<String>, cur: String, back: Boolean): String {
        val i = opts.indexOf(cur).coerceAtLeast(0)
        return opts[(i + (if (back) -1 else 1) + opts.size) % opts.size]
    }

    // "/kittyaddon miningprice <item name> <price|reset>", price like 1500, 2.5k, 1.2m
    private fun priceCommand(args: String) {
        val parts = args.trim().split(Regex("\\s+"))
        if (parts.size < 2) { KittyMsg.send("§cUsage: /kittyaddon miningprice <item name> <price|reset>"); return }
        val name = key(parts.dropLast(1).joinToString(" "))
        val p = parts.last().lowercase()
        if (p == "reset") {
            data.prices.remove(name); changed()
            KittyMsg.send("§a$name uses its market price again."); return
        }
        val mult = when (p.lastOrNull()) { 'k' -> 1e3; 'm' -> 1e6; 'b' -> 1e9; else -> 1.0 }
        val v = (if (mult == 1.0) p else p.dropLast(1)).replace(",", "").toDoubleOrNull()?.times(mult)
        if (v == null || v < 0) { KittyMsg.send("§cCouldn't read the price \"${parts.last()}\"."); return }
        data.prices[name] = v; changed()
        KittyMsg.send("§a$name is now worth §6${Mining.short(v)}§a each in the mining tracker.")
    }

    // ---- resets ----

    fun resetSession(msg: Boolean = true) {
        val s = data.session
        // Saved without the idle time that a pause would still have taken off
        val time = s.timeMs - (unconfirmed.remove(s) ?: 0L)
        if (time >= 60_000) {
            data.history.add(0, SessionLog(System.currentTimeMillis(), time, net(s, null)))
            while (data.history.size > 30) data.history.removeAt(data.history.lastIndex)
        }
        data.session = Tracker(); changed()
        if (msg) KittyMsg.send("§aMining profit session reset.")
    }
    fun resetToday() { data.today = Tracker(); changed(); KittyMsg.send("§aMining profit for today reset.") }
    fun resetTotal() { data.total = Tracker(); changed(); KittyMsg.send("§aMining profit total reset.") }
    fun resetFiesta() { data.fiesta = Tracker(); changed(); KittyMsg.send("§aMining Fiesta profit reset.") }
    fun clearHistory() { data.history.clear(); changed(); KittyMsg.send("§aMining session history cleared.") }
    fun clearHidden() { data.hidden.clear(); changed(); KittyMsg.send("§aNo mining items are hidden now.") }
    fun clearPrices() { data.prices.clear(); changed(); KittyMsg.send("§aCustom mining prices cleared.") }

    private fun load() {
        val f = File(FILE_PATH)
        if (!f.exists()) return
        try { data = GSON.fromJson(f.readText(), Persisted::class.java) ?: Persisted() }
        catch (e: Exception) { com.exkor.kittyaddon.features.SafeFiles.quarantine(f, e); data = Persisted() }
    }

    private fun save(force: Boolean) {
        if (!dirty) return
        val now = System.currentTimeMillis()
        if (!force && now - lastSaveMs < 30_000L) return
        dirty = false; lastSaveMs = now
        val json = GSON.toJson(data)
        com.exkor.kittyaddon.features.IoExecutor.execute { com.exkor.kittyaddon.features.SafeFiles.writeAtomic(File(FILE_PATH), json) }
    }
}
