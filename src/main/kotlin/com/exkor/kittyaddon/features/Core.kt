// Shared layer for the island features: settings, events, location, chat and item helpers.
package com.exkor.kittyaddon.features

import com.exkor.kittyaddon.KittyAddon
import com.exkor.kittyaddon.skyblock.Prices
import com.exkor.kittyaddon.skyblock.SkyBlockState
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvent
import net.minecraft.world.item.ItemStack
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.function.Predicate

/** Marks a settings field that's saved to config/kittyaddon/features.json. */
@Target(AnnotationTarget.FIELD)
@Retention(AnnotationRetention.RUNTIME)
annotation class ConfigValue

/** Saves and loads every registered settings object's @ConfigValue fields, keyed by object then field name. */
object FmConfig {
    @JvmStatic val file = FabricLoader.getInstance().configDir.resolve("kittyaddon/features.json")
    private val objects = ArrayList<Any>()
    private val gson = GsonBuilder().setPrettyPrinting().create()

    @JvmStatic
    fun register(vararg settings: Any) {
        objects.addAll(settings)
        load()
    }

    private fun fields(o: Any) = o.javaClass.declaredFields.filter { it.isAnnotationPresent(ConfigValue::class.java) }.onEach { it.isAccessible = true }

    @JvmStatic
    fun load() {
        if (!Files.exists(file)) return
        try {
            val root = JsonParser.parseString(Files.readString(file)).asJsonObject
            for (o in objects) {
                val section = root.getAsJsonObject(o.javaClass.simpleName) ?: continue
                for (f in fields(o)) {
                    val v = section.get(f.name) ?: continue
                    try { f.set(o, gson.fromJson(v, f.genericType)) } catch (_: Exception) { }
                }
            }
        } catch (e: Exception) {
            KittyAddon.LOGGER.warn("Couldn't read {}", file, e)
        }
    }

    @JvmStatic
    fun save() {
        try {
            val root = JsonObject()
            for (o in objects) {
                val section = JsonObject()
                for (f in fields(o)) section.add(f.name, gson.toJsonTree(f.get(o), f.genericType))
                root.add(o.javaClass.simpleName, section)
            }
            Files.createDirectories(file.parent)
            Files.writeString(file, gson.toJson(root))
        } catch (e: Exception) {
            KittyAddon.LOGGER.warn("Couldn't save {}", file, e)
        }
    }
}

class EventHandler<T> {
    private val listeners = CopyOnWriteArrayList<T>()

    fun register(listener: T) { listeners.add(listener) }

    fun isEmpty(): Boolean = listeners.isEmpty()

    fun invoke(action: Predicate<T>): Boolean {
        var cancelled = false
        for (l in listeners) {
            try { if (action.test(l)) cancelled = true } catch (t: Throwable) { KittyAddon.LOGGER.warn("Feature listener failed", t) }
        }
        return cancelled
    }
}

fun interface GameMessageEvent { fun onMessage(text: Component): Boolean }
fun interface WorldEvent { fun onWorld(): Boolean }
fun interface LocationChangeEvent { fun onChange(loc: Location): Boolean }
fun interface PacketEvent { fun onPacket(packet: net.minecraft.network.protocol.Packet<*>): Boolean }
fun interface ParticleEvent { fun onParticle(packet: net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket): Boolean }
fun interface SoundPacketEvent { fun onSoundPacket(packet: net.minecraft.network.protocol.game.ClientboundSoundPacket): Boolean }
fun interface PlaySoundEvent { fun onSound(soundEvent: SoundEvent, volume: Float, pitch: Float): Boolean }

object Events {
    @JvmField val ON_GAME_MESSAGE = EventHandler<GameMessageEvent>()
    @JvmField val ON_WORLD_CHANGE = EventHandler<WorldEvent>()
    @JvmField val ON_LOCATION_CHANGE = EventHandler<LocationChangeEvent>()
    @JvmField val ON_PACKET = EventHandler<PacketEvent>()
    @JvmField val ON_PARTICLE = EventHandler<ParticleEvent>()
    @JvmField val ON_SOUND = EventHandler<PlaySoundEvent>()
    /** The whole sound packet (position included); returning true mutes it. */
    @JvmField val ON_SOUND_PACKET = EventHandler<SoundPacketEvent>()

    @JvmStatic fun gameMessage(text: Component) { ON_GAME_MESSAGE.invoke { it.onMessage(text) } }
    @JvmStatic fun worldChange() { ON_WORLD_CHANGE.invoke { it.onWorld() } }
    /** Called by the packet mixin before vanilla handles a packet; true cancels it. */
    @JvmStatic fun packet(packet: net.minecraft.network.protocol.Packet<*>): Boolean {
        var cancel = ON_PACKET.invoke { it.onPacket(packet) }
        if (packet is net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket) cancel = ON_PARTICLE.invoke { it.onParticle(packet) } || cancel
        if (packet is net.minecraft.network.protocol.game.ClientboundSoundPacket) cancel = ON_SOUND.invoke { it.onSound(packet.sound.value(), packet.volume, packet.pitch) } || cancel
        if (packet is net.minecraft.network.protocol.game.ClientboundSoundPacket) cancel = ON_SOUND_PACKET.invoke { it.onSoundPacket(packet) } || cancel
        return cancel
    }
}

/** The island you're on, from the tab list's "Area:" line. */
enum class Location(val name2: String) {
    UNKNOWN("Unknown"), DUNGEON("Dungeon"), DUNGEON_HUB("Dungeon Hub"), PRIVATE_ISLAND("Private Island"), HUB("Hub"),
    GALATEA("Galatea"), THE_PARK("The Park"), THE_FARMING_ISLANDS("The Farming Islands"), GOLD_MINE("Gold Mine"),
    DEEP_CAVERNS("Deep Caverns"), DWARVEN_MINES("Dwarven Mines"), CRYSTAL_HOLLOWS("Crystal Hollows"),
    SPIDERS_DEN("Spider's Den"), THE_END("The End"), CRIMSON_ISLE("Crimson Isle"), GARDEN("Garden"), THE_RIFT("The Rift"),
    BACKWATER_BAYOU("Backwater Bayou"), JERRYS_WORKSHOP("Jerry's Workshop"), MINESHAFT("Mineshaft"),
    DARK_AUCTION("Dark Auction"), KUUDRA("Kuudra");

    companion object {
        @JvmStatic var current: Location = UNKNOWN; private set
        private var tick = 0

        @JvmStatic fun `in`(loc: Location): Boolean = current == loc

        /** Every few ticks: re-read the area line and fire ON_LOCATION_CHANGE when it changes. */
        @JvmStatic fun update() {
            if (tick++ % 10 != 0) return
            val next = detect()
            if (next != current) {
                current = next
                Events.ON_LOCATION_CHANGE.invoke { it.onChange(next) }
            }
        }

        private fun detect(): Location {
            if (!SkyBlockState.isOnSkyBlock()) return UNKNOWN
            for (e in TabListCache.entries) {
                val s = e.stripped.trim()
                if (s.startsWith("Dungeon:")) return DUNGEON
                if (!s.startsWith("Area:")) continue
                val name = s.removePrefix("Area:").trim()
                if (name.contains("Kuudra")) return KUUDRA
                if (name.startsWith("Mineshaft")) return MINESHAFT
                return entries.firstOrNull { it.name2.equals(name, true) } ?: UNKNOWN
            }
            return UNKNOWN
        }
    }
}

/** Tab list lines with and without formatting. */
object TabListCache {
    class Entry(val text: Component) {
        val stripped: String = Constants.STRIP_COLOR_REGEX.replace(text.string, "")
    }

    private var cached: List<Entry> = emptyList()
    private var cachedAt = 0L

    /** Parsed once per tick at most; many features read it every tick. */
    @JvmStatic val entries: List<Entry>
        get() {
            val connection = Minecraft.getInstance().connection ?: return emptyList()
            val now = System.nanoTime()
            if (now - cachedAt > 50_000_000L) {
                cached = connection.listedOnlinePlayers.mapNotNull { it.tabListDisplayName }.map { Entry(it) }
                cachedAt = now
            }
            return cached
        }
}

object Constants {
    @JvmField val STRIP_COLOR_REGEX = Regex("§.")
}

object Misc {
    @JvmStatic fun addChatMessage(text: Component) { Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(text) }

    /** Shows a title for about {@code ms} milliseconds, replacing whatever's on screen. */
    @JvmStatic @JvmOverloads fun forceTitle(title: Component, subtitle: Component, ms: Int = 2000) {
        val hud = Minecraft.getInstance().gui.hud
        hud.setTimes(2, Math.max(ms / 50 - 6, 1), 4)
        hud.setTitle(title)
        hud.setSubtitle(subtitle)
    }

    @JvmStatic fun sendSound2D(sound: SoundEvent, volume: Float, pitch: Float) {
        if (!com.exkor.kittyaddon.config.KittyConfig.get().sounds) return
        Minecraft.getInstance().soundManager.play(SimpleSoundInstance.forUI(sound, pitch, volume))
    }

    @JvmStatic fun sendSound(sound: SoundEvent, volume: Float, pitch: Float) = sendSound2D(sound, volume, pitch)
}

object KittyMsg {
    private val PREFIX = "§d[KittyAddon] §r"

    @JvmStatic fun send(text: String) = Misc.addChatMessage(Component.literal(PREFIX + text))
}

/** Commands sent for you (party announcements), spaced out so Hypixel doesn't drop them. */
object ChatQueue {
    private val queue = ArrayDeque<String>()
    private var lastSent = 0L

    @JvmStatic fun enqueue(command: String) { queue.addLast(command) }

    @JvmStatic fun tick() {
        val connection = Minecraft.getInstance().player?.connection ?: return
        if (queue.isEmpty() || System.currentTimeMillis() - lastSent < 1200) return
        lastSent = System.currentTimeMillis()
        connection.sendCommand(queue.removeFirst())
    }
}

/** Whether you're in a party, from the tab list's Party widget. */
object PartyUtil {
    private val PARTY = Regex("""Party \((\d+)\)""")

    @JvmStatic fun isInParty(): Boolean = TabListCache.entries.any { it.stripped.trim().matches(PARTY) && !it.stripped.contains("(1)") }
}

object ItemUtil {
    @JvmStatic fun getId(stack: ItemStack?): String? {
        val data = stack?.get(DataComponents.CUSTOM_DATA) ?: return null
        return data.copyTag().getString("id").orElse(null)
    }

    @JvmStatic fun getUuid(stack: ItemStack?): String? {
        val data = stack?.get(DataComponents.CUSTOM_DATA) ?: return null
        return data.copyTag().getString("uuid").orElse(null)
    }
}

/** Item ids by display name and prices, through KittyAddon's price data. */
object ItemsDb {
    @JvmStatic fun isLoaded(): Boolean = true
    @JvmStatic fun ensureLoaded() { }
    @JvmStatic fun idFor(name: String): String? = com.exkor.kittyaddon.skyblock.ItemValue.idOf(Constants.STRIP_COLOR_REGEX.replace(name, ""))
    /** Item data (tier etc.) isn't loaded in KittyAddon, so callers fall back to their defaults. */
    @JvmStatic fun get(id: String): JsonObject? = null
}

object CroesusPrices {
    @JvmStatic fun refreshIfStale() = Prices.refreshIfStale()
    /** Lowest BIN or bazaar sell price. */
    @JvmStatic fun price(id: String): Double = Prices.get(id) ?: 0.0
    @JvmStatic fun bazaarPrice(id: String, sellOffer: Boolean): Double = price(id)
}

object IoExecutor {
    private val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "KittyAddon IO").apply { isDaemon = true } }
    @JvmStatic fun execute(task: Runnable) = pool.execute(task)
}

object SafeFiles {
    @JvmStatic fun writeAtomic(path: java.nio.file.Path, text: String) {
        Files.createDirectories(path.parent)
        val tmp = path.resolveSibling(path.fileName.toString() + ".tmp")
        Files.writeString(tmp, text)
        Files.move(tmp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }

    @JvmStatic fun writeAtomic(file: java.io.File, text: String) = writeAtomic(file.toPath(), text)
    @JvmStatic fun quarantine(file: java.io.File, t: Throwable?) {
        KittyAddon.LOGGER.warn("Couldn't read {}, moved it aside", file, t)
        quarantine(file.toPath())
    }

    @JvmStatic fun quarantine(path: java.nio.file.Path, t: Throwable?) {
        KittyAddon.LOGGER.warn("Couldn't read {}, moved it aside", path, t)
        quarantine(path)
    }

    @JvmStatic fun quarantine(path: java.nio.file.Path) {
        try { Files.move(path, path.resolveSibling(path.fileName.toString() + ".broken"), java.nio.file.StandardCopyOption.REPLACE_EXISTING) } catch (_: Exception) { }
    }
}

/** Number and time formatting shared by the trackers. */
object Fmt {
    @JvmStatic fun short(v: Double): String {
        val a = Math.abs(v)
        return when {
            a >= 1e9 -> "%.2fB".format(v / 1e9)
            a >= 1e6 -> "%.2fM".format(v / 1e6)
            a >= 1e3 -> "%.1fK".format(v / 1e3)
            else -> "%.0f".format(v)
        }
    }

    @JvmStatic fun fmtTime(ms: Long): String {
        val s = ms / 1000
        val d = s / 86400; val h = s % 86400 / 3600; val m = s % 3600 / 60
        return if (d > 0) "${d}d ${h}h ${m}m" else if (h > 0) "${h}h ${m}m" else "${m}m ${s % 60}s"
    }

    @JvmStatic fun f0(v: Double): String = "%.0f".format(v)
    @JvmStatic fun f1(v: Double): String = "%.1f".format(v)
    @JvmStatic fun f2(v: Double): String = "%.2f".format(v)
    @JvmStatic fun grouped(v: Long): String = String.format("%,d", v)
}

fun interface SlotEvent { fun draw(drawContext: net.minecraft.client.gui.GuiGraphicsExtractor, item: ItemStack, x: Int, y: Int) }

/** Drawing on container slots, before and after vanilla draws the item. */
object DrawEvents {
    @JvmField var currentSlot: net.minecraft.world.inventory.Slot? = null
    @JvmField var INVENTORY_SLOT_AFTER = EventHandler<SlotEvent>()
    @JvmField var INVENTORY_SLOT_BEFORE = EventHandler<SlotEvent>()

    @JvmStatic fun slot(ctx: net.minecraft.client.gui.GuiGraphicsExtractor, slot: net.minecraft.world.inventory.Slot, after: Boolean) {
        val handler = if (after) INVENTORY_SLOT_AFTER else INVENTORY_SLOT_BEFORE
        if (handler.isEmpty()) return
        currentSlot = slot
        try { handler.invoke { it.draw(ctx, slot.item, slot.x, slot.y); false } } finally { currentSlot = null }
    }
}

object Http {
    @JvmField val CLIENT: java.net.http.HttpClient = java.net.http.HttpClient.newBuilder()
        .connectTimeout(java.time.Duration.ofSeconds(10)).followRedirects(java.net.http.HttpClient.Redirect.NORMAL).build()
}

/**
 * Player profile lookups. There's no profile source for these yet, so lookups
 * return nothing and features that need them (Rift nametag stats) stay empty.
 */
object HypixelApi {
    @JvmStatic fun getMemberByName(name: String, callback: (JsonObject?) -> Unit) = callback(null)
}

object Roman {
    private val VALUES = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)

    @JvmStatic fun toInt(s: String): Int {
        var total = 0
        for (i in s.indices) {
            val v = VALUES[s[i]] ?: return 0
            val next = if (i + 1 < s.length) VALUES[s[i + 1]] ?: 0 else 0
            total += if (v < next) -v else v
        }
        return total
    }
}

/** Named sound presets, played only when KittyAddon's Sounds setting is on. */
object SoundManager {
    private val PRESETS: Map<String, Any> = linkedMapOf(
        "Note: Pling" to net.minecraft.sounds.SoundEvents.NOTE_BLOCK_PLING, "Note: Harp" to net.minecraft.sounds.SoundEvents.NOTE_BLOCK_HARP,
        "Note: Bell" to net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BELL, "Note: Bass" to net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BASS,
        "Blaze Hit" to net.minecraft.sounds.SoundEvents.BLAZE_HURT, "Fire Ignite" to net.minecraft.sounds.SoundEvents.FLINTANDSTEEL_USE,
        "Orb Pickup" to net.minecraft.sounds.SoundEvents.EXPERIENCE_ORB_PICKUP, "Item Break" to net.minecraft.sounds.SoundEvents.ITEM_BREAK,
        "Guardian Hit" to net.minecraft.sounds.SoundEvents.GUARDIAN_HURT, "Anvil Land" to net.minecraft.sounds.SoundEvents.ANVIL_LAND,
        "Amethyst" to net.minecraft.sounds.SoundEvents.AMETHYST_BLOCK_CHIME, "Arrow Hit" to net.minecraft.sounds.SoundEvents.ARROW_HIT,
        "Arrow Hit Player" to net.minecraft.sounds.SoundEvents.ARROW_HIT_PLAYER, "Bow Shoot" to net.minecraft.sounds.SoundEvents.ARROW_SHOOT,
        "Crit" to net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_CRIT, "Levelup" to net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP,
        "Villager Yes" to net.minecraft.sounds.SoundEvents.VILLAGER_YES, "Dispenser" to net.minecraft.sounds.SoundEvents.DISPENSER_DISPENSE,
        "Totem" to net.minecraft.sounds.SoundEvents.TOTEM_USE,
    )

    val allSoundIds: List<String> by lazy { net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.keySet().map { it.toString() }.sorted() }
    val shortlist: List<String> = listOf("minecraft:block.note_block.pling", "minecraft:block.note_block.harp", "minecraft:block.note_block.bell",
        "minecraft:entity.experience_orb.pickup", "minecraft:entity.player.levelup", "minecraft:block.anvil.land")

    private fun resolve(v: Any?): SoundEvent = when (v) {
        is SoundEvent -> v
        is net.minecraft.core.Holder<*> -> v.value() as SoundEvent
        else -> net.minecraft.sounds.SoundEvents.NOTE_BLOCK_PLING.value()
    }

    @JvmStatic fun preset(name: String?): SoundEvent {
        if (name.isNullOrBlank()) return net.minecraft.sounds.SoundEvents.NOTE_BLOCK_PLING.value()
        PRESETS[name]?.let { return resolve(it) }
        val id = net.minecraft.resources.Identifier.tryParse(if (':' in name) name else "minecraft:$name")
        return id?.let { net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.getOptional(it).orElse(null) } ?: net.minecraft.sounds.SoundEvents.NOTE_BLOCK_PLING.value()
    }

    private val lastPlayed = java.util.concurrent.ConcurrentHashMap<String, Long>()

    @JvmStatic @JvmOverloads fun play(sound: SoundEvent, volume: Float = 1f, pitch: Float = 1f, key: String? = null, debounceMs: Long = 0L): Boolean {
        if (key != null && debounceMs > 0L) {
            val now = System.currentTimeMillis()
            val prev = lastPlayed[key]
            if (prev != null && now - prev < debounceMs) return false
            lastPlayed[key] = now
        }
        Misc.sendSound(sound, volume, pitch)
        return true
    }

    @JvmStatic @JvmOverloads fun play2D(sound: SoundEvent, volume: Float = 1f, pitch: Float = 1f, key: String? = null, debounceMs: Long = 0L): Boolean =
        play(sound, volume, pitch, key, debounceMs)

    @JvmStatic @JvmOverloads fun ping(key: String? = null, debounceMs: Long = 0L): Boolean =
        play(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_PLING.value(), 1f, 2f, key, debounceMs)
}

/** An item's SkyBlock custom data tag. */
fun ItemStack.customDataTag(): net.minecraft.nbt.CompoundTag? = get(DataComponents.CUSTOM_DATA)?.copyTag()

/** 26.3 split particle speed per axis; Hypixel sends the same value on each. Shadowed by the member on 26.2. */
val net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket.maxSpeed: Float
    get() = com.exkor.kittyaddon.compat.Mc.particleSpeed(this)

/** Whether the entity's arm is mid-swing. Shadowed by the member field on 26.2. */
val net.minecraft.world.entity.LivingEntity.swinging: Boolean
    get() = com.exkor.kittyaddon.compat.Mc.isSwinging(this)

/** Runs tasks a number of ticks later on the client thread. */
object Scheduler {
    private class Task(val runnable: Runnable, var ticks: Int)
    private val tasks = ArrayList<Task>()

    @JvmStatic fun scheduleTask(runnable: Runnable, ticks: Int) { synchronized(tasks) { tasks.add(Task(runnable, ticks)) } }

    @JvmStatic fun tick() {
        val due = ArrayList<Task>()
        synchronized(tasks) {
            val it = tasks.iterator()
            while (it.hasNext()) { val t = it.next(); if (--t.ticks <= 0) { due += t; it.remove() } }
        }
        for (t in due) try { t.runnable.run() } catch (e: Throwable) { KittyAddon.LOGGER.warn("Scheduled task failed", e) }
    }
}

/** The key category for feature keybinds (Diana warps etc.). */
object Keybinds {
    private val CATEGORY by lazy { net.minecraft.client.KeyMapping.Category.register(com.exkor.kittyaddon.KittyAddon.id("features")) }
    @JvmStatic fun category(): net.minecraft.client.KeyMapping.Category = CATEGORY
}
