package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.KittyClient
import com.exkor.kittyaddon.config.KittyConfig
import com.exkor.kittyaddon.config.PogObject
import com.exkor.kittyaddon.config.types.ButtonSetting
import com.exkor.kittyaddon.config.types.TextInputSetting
import com.exkor.kittyaddon.config.types.ToggleSetting
import com.exkor.kittyaddon.features.Feature
import com.exkor.kittyaddon.features.KittyMsg
import com.exkor.kittyaddon.render.Cosmetics
import com.exkor.kittyaddon.skyblock.KittyItemUuid
import com.exkor.kittyaddon.utils.GsonUtils
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mojang.blaze3d.platform.NativeImage
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.PlayerInfo
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.core.ClientAsset
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FontDescription
import net.minecraft.network.chat.Style
import net.minecraft.resources.Identifier
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.player.PlayerSkin
import net.minecraft.world.item.ItemStack
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.security.Signature
import java.util.Base64
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Shares your KittyAddon cosmetics with other players using the mod, and shows theirs: the gear you've customized
 * (dyes, trims, helmet skins, models, glint), your cape, your character cosmetics (halo, cat ears, wings, trail,
 * aura, china hat), your SkyBlock level and emblem changes and a cat badge by your name. Everyone connects to one relay
 * with a websocket and proves who it is by signing with the key pair Mojang gives your account (the one signed chat
 * uses), so your login never leaves the game. Item names aren't shared.
 */
object CosmeticsSync: Feature("Share your gear customization, cape, halo, ears, wings, trail, aura, china hat, level and emblem and a KittyAddon badge with other players using the mod, and see theirs.", name = "Cosmetics Sync") {
    /** The relay everyone uses unless the setting below names another. */
    private const val DEFAULT_SERVER = "wss://kittyaddon-cosmetics.exkorrrrr.workers.dev/ws"

    private val server by TextInputSetting("Server", "").withDescription("The relay's wss:// address. Leave empty for the built-in one.")
    private val shareMine by ToggleSetting("Share Mine", true).withDescription("Others using KittyAddon see your gear, cape, cosmetics and badge.")
    private val showOthers by ToggleSetting("Show Others'", true).withDescription("See the gear, capes and cosmetics of others using KittyAddon.")
    private val badges by ToggleSetting("Badges", true).withDescription("A cat by the names of players using KittyAddon, on nametags and in the tab list.")
    private val editCape by ButtonSetting("Edit Cape") { ItemCustomizer.openCape() }
    private val reconnect by ButtonSetting("Reconnect") { disconnect(); retryAt = 0; backoff = MIN_BACKOFF; quiet = false }

    // ---- what's shared ----

    /**
     * A painted cape: [top] fading to [bottom] if set, or a [style] (RAINBOW, cycling through every colour, or KITTY,
     * pink with paw prints), with a cat on the back if [emblem] is set.
     */
    class Cape {
        var top = 0xF2A65A
        var bottom: Int? = null
        var emblem: Int? = null
        var style: String? = null

        fun copy() = Cape().also { it.top = top; it.bottom = bottom; it.emblem = emblem; it.style = style }
        fun key() = "%s_%06x_%s_%s".format(style?.lowercase() ?: "colors", top and 0xFFFFFF,
            bottom?.let { "%06x".format(it and 0xFFFFFF) } ?: "n", emblem?.let { "%06x".format(it and 0xFFFFFF) } ?: "n")
        val animated get() = style == RAINBOW
    }

    const val RAINBOW = "RAINBOW"
    const val KITTY = "KITTY"

    class Mine {
        var cape: Cape? = null
        var badge = true
    }

    /** One worn or held piece: what it is, so a stale change never lands on the wrong item, and its changes. */
    class Gear {
        var item = ""
        var custom: ItemCustomizer.Custom? = null
    }

    class Shared {
        var badge = false
        var cape: Cape? = null
        var gear: Map<String, Gear>? = null
        // The halo, cat ears, wings, trail, aura and china hat settings, as KittyConfig names them
        var cosmetics: JsonObject? = null
        var levelEmblem: LevelEmblem.Look? = null
    }

    private class Peer(val name: String, val shared: Shared, val cosmetics: KittyConfig?)

    private val mine = PogObject("cosmetics", Mine())
    fun cape(): Cape? = mine.get().cape
    fun setCape(c: Cape?) { mine.get().cape = c }
    fun save() = mine.save()

    private val SLOTS = listOf(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND)

    // ---- connection ----

    private const val MIN_BACKOFF = 5_000L
    private const val MAX_BACKOFF = 300_000L
    private val http by lazy { HttpClient.newHttpClient() }
    @Volatile private var socket: WebSocket? = null
    @Volatile private var connecting = false
    @Volatile var connected = false; private set
    @Volatile private var retryAt = 0L
    @Volatile private var backoff = MIN_BACKOFF
    // Errors are said in chat once until a connection works again
    @Volatile private var quiet = false
    private var lastSent: String? = null
    private var ticks = 0
    private val peers = ConcurrentHashMap<UUID, Peer>()
    @Volatile private var peerNames: Set<String> = emptySet()

    /** How many other players using KittyAddon are connected. */
    fun online() = peers.size

    override fun init() {
        ClientTickEvents.END_CLIENT_TICK.register { mc -> if (enabled) tick(mc) }
        moveOldCape()
    }

    /** The cape that used to be its own Visuals feature becomes this one, once. */
    private fun moveOldCape() {
        val old = KittyConfig.get()
        if (!old.cape) return
        if (mine.get().cape == null) mine.get().cape = Cape().also {
            it.top = old.capeColor and 0xFFFFFF
            when (old.capeStyle ?: Cosmetics.CapeStyle.GRADIENT) {
                Cosmetics.CapeStyle.SOLID -> {}
                Cosmetics.CapeStyle.GRADIENT -> it.bottom = old.capeColor2 and 0xFFFFFF
                Cosmetics.CapeStyle.RAINBOW -> it.style = RAINBOW
                Cosmetics.CapeStyle.KITTY -> it.style = KITTY
            }
        }
        mine.save()
        old.cape = false
        KittyConfig.save()
    }

    override fun onDisable() {
        super.onDisable()
        disconnect()
    }

    private fun url() = server.value.trim().ifEmpty { DEFAULT_SERVER }

    private fun tick(mc: Minecraft) {
        val now = System.currentTimeMillis()
        if (socket == null && !connecting && now >= retryAt && mc.player != null && url().isNotEmpty()) connect()
        if (!connected) return
        ticks++
        if (ticks % 600 == 0) socket?.sendText("ping", true)
        if (ticks % 30 == 0) publish(mc)
    }

    private fun connect() {
        val uri = runCatching { URI(url()) }.getOrNull()
        if (uri == null || (uri.scheme != "wss" && uri.scheme != "ws")) {
            if (!quiet) KittyMsg.send("§cCosmetics Sync: the server address should start with wss://")
            quiet = true; retryAt = Long.MAX_VALUE
            return
        }
        connecting = true
        http.newWebSocketBuilder().buildAsync(uri, Listener()).whenComplete { ws, err ->
            connecting = false
            if (err != null) { KittyClient.logger.warn("Cosmetics Sync couldn't connect: ${err.message}"); retry() }
            else socket = ws
        }
    }

    private fun disconnect() {
        socket?.sendClose(WebSocket.NORMAL_CLOSURE, "")
        socket = null; connected = false
        peers.clear(); peerNames = emptySet()
    }

    private fun retry() {
        socket = null; connected = false
        peers.clear(); peerNames = emptySet()
        retryAt = System.currentTimeMillis() + backoff
        backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF)
    }

    private fun send(t: String, body: JsonObject.() -> Unit) {
        val o = JsonObject().apply { addProperty("t", t); body() }
        socket?.sendText(o.toString(), true)
    }

    private class Listener: WebSocket.Listener {
        private val buf = StringBuilder()

        override fun onText(ws: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
            buf.append(data)
            if (last) {
                val text = buf.toString(); buf.setLength(0)
                runCatching { handle(ws, text) }.onFailure { KittyClient.logger.warn("Cosmetics Sync: bad message", it) }
            }
            ws.request(1)
            return null
        }

        override fun onClose(ws: WebSocket, code: Int, reason: String): CompletionStage<*>? {
            if (socket === ws) retry()
            return null
        }

        override fun onError(ws: WebSocket, error: Throwable) {
            KittyClient.logger.warn("Cosmetics Sync connection lost: ${error.message}")
            if (socket === ws) retry()
        }
    }

    private fun handle(ws: WebSocket, text: String) {
        if (text == "pong") return
        val msg = JsonParser.parseString(text).asJsonObject
        when (msg["t"]?.asString) {
            "challenge" -> {
                val serverId = msg["serverId"].asString
                // Signed with the key pair Mojang gave your account (the one signed chat uses); the relay checks
                // Mojang's signature on it, so it knows it's you without your login ever leaving the game
                CompletableFuture.runAsync {
                    val mc = Minecraft.getInstance()
                    val pair = runCatching { mc.profileKeyPairManager.prepareKeyPair().get(20, TimeUnit.SECONDS).orElse(null) }
                        .onFailure { KittyClient.logger.warn("Cosmetics Sync: no profile key: ${it.message}") }.getOrNull()
                    if (socket !== ws) return@runAsync
                    send("auth") {
                        addProperty("name", mc.user.name)
                        addProperty("uuid", mc.user.profileId.toString())
                        if (pair != null) {
                            val data = pair.publicKey().data()
                            val sig = Signature.getInstance("SHA256withRSA").apply { initSign(pair.privateKey()); update(serverId.toByteArray()) }.sign()
                            val b64 = Base64.getEncoder()
                            addProperty("key", b64.encodeToString(data.key().encoded))
                            addProperty("expiresAt", data.expiresAt().toEpochMilli())
                            addProperty("keySig", b64.encodeToString(data.keySignature()))
                            addProperty("sig", b64.encodeToString(sig))
                        }
                    }
                }
            }
            "welcome" -> {
                peers.clear()
                for (u in msg["users"].asJsonArray) runCatching { addPeer(u.asJsonObject) }
                updateNames()
                connected = true; backoff = MIN_BACKOFF; quiet = false
                Minecraft.getInstance().execute { lastSent = null }
            }
            "update" -> { addPeer(msg); updateNames() }
            "leave" -> { peers.remove(UUID.fromString(msg["uuid"].asString)); updateNames() }
            "error" -> {
                val m = msg["message"]?.asString ?: "unknown error"
                KittyClient.logger.warn("Cosmetics Sync: $m")
                if (!quiet) Minecraft.getInstance().execute { KittyMsg.send("§cCosmetics Sync: $m") }
                quiet = true
            }
        }
    }

    private fun addPeer(o: JsonObject) {
        val uuid = UUID.fromString(o["uuid"].asString)
        val data = o["data"]?.takeIf { it.isJsonObject } ?: run { peers[uuid] = Peer(o["name"].asString, Shared(), null); return }
        val shared = runCatching { GsonUtils.gson.fromJson(data, Shared::class.java) }.getOrNull() ?: Shared()
        shared.levelEmblem = shared.levelEmblem?.let(::cleanLook)
        peers[uuid] = Peer(o["name"].asString, shared, shared.cosmetics?.let(::readCosmetics))
        if (shared.gear?.values?.any { it.custom?.animatedHead != null } == true) ItemCustomizer.loadRepo()
    }

    private fun updateNames() {
        peerNames = peers.values.filter { it.shared.badge }.mapTo(HashSet()) { it.name.lowercase() }
        levelLooks = peers.values.mapNotNull { p -> p.shared.levelEmblem?.let { p.name.lowercase() to it } }.toMap()
        levelLooksVersion++
    }

    // ---- level and emblem ----

    @Volatile private var levelLooks: Map<String, LevelEmblem.Look> = emptyMap()
    @Volatile private var levelLooksVersion = 0

    /** Another KittyAddon player's level and emblem, by their name as chat and the tab list show it. */
    fun levelLook(name: String): LevelEmblem.Look? = if (showOthers()) levelLooks[name.lowercase()] else null
    fun hasLevelLooks() = showOthers() && levelLooks.isNotEmpty()
    /** Changes whenever anyone's look does, so cached tab lines are redone. */
    fun levelLooksVersion() = levelLooksVersion

    /** Keeps a shared look to a short line of plain text, so it can't break or flood a chat line. */
    private fun cleanLook(look: LevelEmblem.Look): LevelEmblem.Look? = runCatching {
        fun plain(s: String?, max: Int) = (s ?: "").filter { it != '§' && !it.isISOControl() }.take(max)
        look.apply {
            level = plain(level, 8)
            emblem = plain(emblem, 3)
            levelColor = levelColor?.and(0xFFFFFF)
            emblemColor = emblemColor and 0xFFFFFF
        }.takeUnless { it.isEmpty() }
    }.getOrNull()

    /** Sends your cosmetics when they've changed. */
    private fun publish(mc: Minecraft) {
        val p = mc.player ?: return
        val out = Shared()
        if (shareMine.value) {
            out.badge = mine.get().badge
            out.cape = mine.get().cape
            out.cosmetics = myCosmetics()
            out.levelEmblem = LevelEmblem.mine()
            if (ItemCustomizer.enabled) {
                val gear = HashMap<String, Gear>()
                for (slot in SLOTS) {
                    val stack = p.getItemBySlot(slot)
                    val c = ItemCustomizer.get(ItemCustomizer.uuid(stack))?.copy() ?: continue
                    c.name = null
                    if (c.isEmpty()) continue
                    gear[slot.name] = Gear().also { it.item = itemId(stack); it.custom = c }
                }
                if (gear.isNotEmpty()) out.gear = gear
            }
        }
        val json = GsonUtils.gson.toJsonTree(out)
        val text = json.toString()
        if (text == lastSent) return
        lastSent = text
        send("set") { add("data", json) }
    }

    private fun itemId(stack: ItemStack) = BuiltInRegistries.ITEM.getKey(stack.item).toString()

    // ---- character cosmetics ----

    // The KittyConfig settings that make up the character cosmetics (not the china hat's "on everyone" option)
    private val COSMETIC_FIELDS = Regex("^(halo|catEars|wing|trail|aura|chinaHat(?!Others)|kittyCoat)")

    private fun myCosmetics(): JsonObject {
        val all = GsonUtils.gson.toJsonTree(KittyConfig.get()).asJsonObject
        return JsonObject().also { out -> all.entrySet().filter { COSMETIC_FIELDS.containsMatchIn(it.key) }.forEach { out.add(it.key, it.value) } }
    }

    /** Another player's cosmetics as settings to draw them with, kept to the ranges the menu allows. */
    private fun readCosmetics(json: JsonObject): KittyConfig? = runCatching {
        val only = JsonObject().also { out -> json.entrySet().filter { COSMETIC_FIELDS.containsMatchIn(it.key) }.forEach { out.add(it.key, it.value) } }
        GsonUtils.gson.fromJson(only, KittyConfig::class.java).apply {
            haloSize = haloSize.coerceIn(0.15f, 0.6f)
            wingSize = wingSize.coerceIn(0.5f, 1.6f)
            auraSize = auraSize.coerceIn(0.3f, 1.5f)
            chinaHatSize = chinaHatSize.coerceIn(0.3f, 1.2f)
            chinaHatHeight = chinaHatHeight.coerceIn(0.05f, 0.8f)
            chinaHatOpacity = chinaHatOpacity.coerceIn(0.1f, 1f)
            chinaHatSegments = chinaHatSegments.coerceIn(6, 64)
            if (wingStyle == null) wingStyle = Cosmetics.WingStyle.FEATHER
            if (trailType == null) trailType = Cosmetics.TrailType.HEARTS
            if (kittyCoat == null) kittyCoat = KittyConfig().kittyCoat
        }
    }.getOrNull()

    /** The cosmetics of the KittyAddon player with this entity id, or null for anyone else (or when not shown). */
    @JvmStatic fun cosmetics(entityId: Int): KittyConfig? {
        if (!showOthers()) return null
        val player = Minecraft.getInstance().level?.getEntity(entityId) as? AbstractClientPlayer ?: return null
        return peers[player.uuid]?.cosmetics
    }

    // ---- hooks for the mixins ----

    private fun showOthers() = enabled && showOthers.value

    /**
     * Before another player is drawn, marks their worn and held items with that player's shared changes, so the gear
     * hooks find them. Copies the renderer makes keep the mark.
     */
    @JvmStatic fun beforeExtract(entity: Entity) {
        if (entity !is AbstractClientPlayer) return
        val peer = if (showOthers() && entity !== Minecraft.getInstance().player) peers[entity.uuid] else null
        for (slot in SLOTS) {
            val stack = entity.getItemBySlot(slot)
            if (stack.isEmpty) continue
            val g = peer?.shared?.gear?.get(slot.name)
            (stack as KittyItemUuid).`kittyaddon$setRemote`(if (g != null && g.item == itemId(stack)) g.custom else null)
        }
    }

    /** Another player's change to this item, if it's marked with one. */
    @JvmStatic fun remote(stack: ItemStack): ItemCustomizer.Custom? =
        if (!enabled) null else (stack as KittyItemUuid).`kittyaddon$remote`() as? ItemCustomizer.Custom

    @JvmStatic fun skin(player: AbstractClientPlayer, original: PlayerSkin): PlayerSkin {
        val mc = Minecraft.getInstance()
        val cape = when {
            player === mc.player -> mine.get().cape
            showOthers() -> peers[player.uuid]?.shared?.cape
            else -> null
        } ?: return original
        val tex = capeTexture(cape) ?: return original
        return PlayerSkin(original.body(), tex, tex, original.model(), original.secure())
    }

    private val BADGE_FONT = FontDescription.Resource(Identifier.fromNamespaceAndPath("kittyaddon", "badge"))
    private val BADGE: Component = Component.literal("").withStyle(Style.EMPTY.withFont(BADGE_FONT).withColor(0xF2A65A).withItalic(false).withBold(false))

    private fun badged(name: Component): Component = Component.empty().append(BADGE).append(" ").append(name)

    private fun hasBadge(uuid: UUID): Boolean {
        if (!enabled || !badges.value) return false
        if (uuid == Minecraft.getInstance().player?.uuid) return connected && shareMine.value && mine.get().badge
        return peers[uuid]?.shared?.badge == true
    }

    @JvmStatic fun nameTag(entity: Entity, tag: Component?): Component? = if (tag != null && hasBadge(entity.uuid)) badged(tag) else tag

    private val NON_WORD = Regex("[^A-Za-z0-9_]+")

    @JvmStatic fun tabName(info: PlayerInfo, name: Component): Component {
        if (!enabled || !badges.value) return name
        if (hasBadge(info.profile.id())) return badged(name)
        // Hypixel's SkyBlock tab list is made of stand-in entries, so their text is matched against mod users' names
        val names = peerNames
        val me = Minecraft.getInstance().user.name.lowercase().takeIf { connected && shareMine.value && mine.get().badge }
        if (names.isEmpty() && me == null) return name
        val words = name.string.split(NON_WORD)
        return if (words.any { val w = it.lowercase(); w in names || w == me }) badged(name) else name
    }

    // ---- cape textures ----

    private class CapeTexture(val asset: ClientAsset.ResourceTexture, val texture: DynamicTexture, var paintedAt: Long)
    private val capes = HashMap<String, CapeTexture>()

    // A cat face, as on the badge, and the old cape's paw print
    private val CAT = listOf("X......X", "XX....XX", "XXXXXXXX", "X..XX..X", "XXXXXXXX", "XXX..XXX", ".XXXXXX.")
    private val PAW = listOf(".X.X.", "X...X", ".XXX.", ".XXX.")

    private fun capeTexture(cape: Cape): ClientAsset.ResourceTexture? {
        val key = cape.key()
        val now = System.currentTimeMillis()
        capes[key]?.let { c ->
            // A rainbow cape is repainted as it cycles
            if (cape.animated && now - c.paintedAt >= 50 && Minecraft.getInstance().isSameThread) {
                paint(c.texture.pixels!!, cape, now); c.texture.upload(); c.paintedAt = now
            }
            return c.asset
        }
        val mc = Minecraft.getInstance()
        if (!mc.isSameThread) return null
        if (capes.size > 64) { capes.values.forEach { mc.textureManager.release(it.asset.texturePath()) }; capes.clear() }
        val img = NativeImage(64, 32, true)
        paint(img, cape, now)
        val id = Identifier.fromNamespaceAndPath("kittyaddon", "cape/$key")
        val texture = DynamicTexture({ "KittyAddon cape" }, img)
        mc.textureManager.register(id, texture)
        return ClientAsset.ResourceTexture(id, id).also { capes[key] = CapeTexture(it, texture, now) }
    }

    /** The colour at row [r] (0 to 15, top to bottom) and column [c] (0 to 9) of the cape. */
    private fun capeColor(cape: Cape, r: Int, c: Int, now: Long): Int = when (cape.style) {
        RAINBOW -> Mth.hsvToRgb(((now % 4000) / 4000f + r / 16f * 0.6f) % 1f, 0.7f, 1f)
        KITTY -> {
            // Pink with dark paw prints, staggered
            val pr = r % 8; val pc = (c + (r / 8) * 5) % 10
            if (pr < PAW.size && pc < 5 && PAW[pr][pc] == 'X') 0x26232B else if ((r + c) % 2 == 0) 0xFF8FC4 else 0xFF9ACB
        }
        else -> cape.bottom?.let { ItemCustomizer.mix(cape.top, it, r / 15f) } ?: cape.top
    }

    private fun paint(img: NativeImage, cape: Cape, now: Long) {
        // The cape (a 10x16x1 box from 0,0: the outside face at 1,1 and the inside at 12,1) and the elytra (from 22,0)
        for (y in 0 until 17) for (x in 0 until 22) {
            val c = when (x) { in 1..10 -> x - 1; in 12..21 -> 21 - x; else -> 0 }
            img.setPixel(x, y, capeColor(cape, (y - 1).coerceIn(0, 15), c, now) or 0xFF000000.toInt())
        }
        for (y in 0 until 22) for (x in 22 until 46) img.setPixel(x, y, capeColor(cape, y * 15 / 21, (x - 22) % 10, now) or 0xFF000000.toInt())
        cape.emblem?.let { e ->
            // On both big faces, so it shows whichever way the cape is turned
            for (fx in listOf(1, 12)) for ((row, line) in CAT.withIndex()) for ((col, ch) in line.withIndex())
                if (ch == 'X') img.setPixel(fx + 1 + col, 1 + 4 + row, e or 0xFF000000.toInt())
        }
    }
}
