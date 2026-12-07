package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.config.PogObject
import com.exkor.kittyaddon.config.types.ButtonSetting
import com.exkor.kittyaddon.config.types.ToggleSetting
import com.exkor.kittyaddon.features.Feature
import com.exkor.kittyaddon.features.KittyMsg
import com.exkor.kittyaddon.init.NetworkLoop
import com.exkor.kittyaddon.mixin.AbstractContainerScreenAccessor
import com.exkor.kittyaddon.skyblock.KittyItemUuid
import com.exkor.kittyaddon.utils.ThreadUtils
import com.exkor.kittyaddon.utils.location.LocationUtils
import com.exkor.kittyaddon.utils.network.WebUtils
import com.google.common.collect.ImmutableMultimap
import com.google.gson.JsonParser
import com.mojang.authlib.GameProfile
import com.mojang.authlib.properties.Property
import com.mojang.authlib.properties.PropertyMap
import com.mojang.serialization.JsonOps
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.Screens
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.core.RegistryAccess
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentSerialization
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ResolvableProfile
import net.minecraft.world.item.equipment.EquipmentAsset
import net.minecraft.world.item.equipment.EquipmentAssets
import net.minecraft.world.item.equipment.trim.ArmorTrim
import java.util.Base64
import java.util.UUID
import kotlin.math.cbrt
import kotlin.math.pow

/**
 * Item customization, laid out and working like Skyblocker's "Customize Your Gear": your own items' name (rich text),
 * glint, item model, armor dye (solid or an animated keyframe fade), armor trim, armor model and helmet skin (any SkyBlock
 * head, or an animated one). Saved per SkyBlock item uuid, so it follows the item and only that copy changes. Only you see
 * it, unless Cosmetics Sync shares it with others using KittyAddon. Open with /ka custom or the button in your inventory.
 */
object ItemCustomizer: Feature("Change how your own gear looks: name, dye, trim, glint, model and helmet skin. Cosmetics Sync can share it with others using KittyAddon.", name = "Item Customization") {
    private val open by ButtonSetting("Open Editor") { openScreen(false) }
    private val inventoryButton by ToggleSetting("Inventory Button", true).withDescription("A small button by your player in the inventory that opens the editor.")

    class Key(val color: Int, val time: Float)

    /** An animated dye: fades through keyframes (time 0 to 1) over [duration] seconds, [delay] seconds behind. */
    class Anim(val keys: List<Key>, val cycleBack: Boolean, val delay: Float, val duration: Float) {
        fun with(keys: List<Key> = this.keys, cycleBack: Boolean = this.cycleBack, delay: Float = this.delay, duration: Float = this.duration) =
            Anim(keys, cycleBack, delay, duration)
    }

    /** One item's changes; null leaves that part alone. Gson skips constructors, so nothing relies on defaults. */
    class Custom {
        // The name as text component JSON
        var name: String? = null
        var glint: Boolean? = null
        var model: String? = null
        var dye: Int? = null
        var anim: Anim? = null
        var trimMaterial: String? = null
        var trimPattern: String? = null
        var armorModel: String? = null
        var head: String? = null
        var animatedHead: String? = null

        fun isEmpty() = name == null && glint == null && model == null && dye == null && anim == null && trimPattern == null &&
            armorModel == null && head == null && animatedHead == null

        fun copy() = Custom().also {
            it.name = name; it.glint = glint; it.model = model; it.dye = dye; it.anim = anim; it.trimMaterial = trimMaterial
            it.trimPattern = trimPattern; it.armorModel = armorModel; it.head = head; it.animatedHead = animatedHead
        }
    }

    private val data = PogObject("item_customization", HashMap<String, Custom>())
    private val names = HashMap<String, Component>()
    private val profiles = HashMap<String, ResolvableProfile>()
    private val trims = HashMap<String, ArmorTrim>()
    private var trimsFrom: RegistryAccess? = null

    // From the NEU repo: animated helmet skins and Hypixel's dyes
    class AnimatedHead(val ticks: Int, val frames: List<String>)
    @Volatile var animatedHeads: Map<String, AnimatedHead> = emptyMap(); private set
    @Volatile var staticDyes: Map<String, Int> = emptyMap(); private set
    @Volatile var animatedDyes: Map<String, List<Int>> = emptyMap(); private set
    private var repoLoaded = false
    private const val REPO = "https://raw.githubusercontent.com/NotEnoughUpdates/NotEnoughUpdates-REPO/master/constants/"

    override fun init() {
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (enabled && inventoryButton.value && screen is InventoryScreen && LocationUtils.inSkyblock)
                Screens.getWidgets(screen).add(InventoryButton(screen))
        }
    }

    fun openScreen(itemTab: Boolean) {
        // With item customization off, the cape is still there to change
        if (!enabled) { openCape(); return }
        loadRepo()
        open(if (itemTab) 1 else 0)
    }

    /** The editor on its Cape tab, which works whether or not item customization is on. */
    fun openCape() = open(2)

    private fun open(tab: Int) {
        val mc = Minecraft.getInstance()
        val parent = mc.gui.screen()?.takeIf { it !is ChatScreen }
        mc.schedule { mc.gui.setScreen(CustomizeScreen(parent, tab)) }
    }

    // GitHub serves these as plain text, so they're read as text and parsed here
    private suspend fun repoJson(file: String): Result<JsonObject> = WebUtils.get(REPO + file).mapCatching {
        Json.parseToJsonElement(it.bodyAsText()).jsonObject
    }

    fun loadRepo() {
        if (repoLoaded) return
        repoLoaded = true
        ThreadUtils.async {
            repoJson("animatedskulls.json").onSuccess { json ->
                animatedHeads = json["skins"]?.jsonObject?.mapNotNull { (id, v) ->
                    val o = v.jsonObject
                    val frames = o["textures"]?.jsonArray?.map { it.jsonPrimitive.content.substringAfter(':') }.orEmpty()
                    if (frames.isEmpty()) null else id to AnimatedHead(maxOf(1, o["ticks"]?.jsonPrimitive?.intOrNull ?: 1), frames)
                }?.toMap().orEmpty()
            }.onFailure { repoLoaded = false }
            repoJson("dyes.json").onSuccess { json ->
                staticDyes = json["static"]?.jsonObject?.mapNotNull { (k, v) -> hex(v.jsonPrimitive.content)?.let { k to it } }?.toMap().orEmpty()
                animatedDyes = json["animated"]?.jsonObject?.mapNotNull { (k, v) ->
                    val colors = v.jsonArray.mapNotNull { hex(it.jsonPrimitive.content) }
                    if (colors.size < 2) null else k to colors
                }?.toMap().orEmpty()
            }.onFailure { repoLoaded = false }
        }
    }

    private fun hex(s: String) = s.trim().removePrefix("#").toIntOrNull(16)

    fun skulls(): List<NetworkLoop.Skull> = NetworkLoop.skulls

    @JvmStatic fun uuid(stack: ItemStack): String = if (stack.isEmpty) "" else (stack as KittyItemUuid).`kittyaddon$uuid`()

    private fun active() = enabled && data.get().isNotEmpty()

    private fun of(stack: ItemStack): Custom? {
        if (stack.isEmpty) return null
        CosmeticsSync.remote(stack)?.let { return it }
        if (!active()) return null
        val id = uuid(stack)
        return if (id.isEmpty()) null else data.get()[id]
    }

    fun get(uuid: String): Custom? = data.get()[uuid]
    fun edit(uuid: String, block: Custom.() -> Unit) {
        if (uuid.isEmpty()) return
        val c = data.get()[uuid] ?: Custom()
        c.block()
        put(uuid, c)
    }
    fun put(uuid: String, c: Custom?) { if (c == null || c.isEmpty()) data.get().remove(uuid) else data.get()[uuid] = c; names.clear() }
    fun snapshot(): Map<String, Custom> = data.get().mapValues { it.value.copy() }
    fun restore(from: Map<String, Custom>) { data.get().clear(); from.forEach { (k, v) -> data.get()[k] = v.copy() }; names.clear() }
    fun save() { data.get().entries.removeIf { it.value.isEmpty() }; data.save() }

    // Names are kept as component JSON

    fun nameToJson(c: Component): String = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, c).result().map { it.toString() }.orElse("")
    fun nameFromJson(json: String): Component? = runCatching {
        ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json)).result().orElse(null)
    }.getOrNull()

    /** The 16 chat colours by code (0-9, a-f), with their names. */
    val CHAT_COLORS = intArrayOf(0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
        0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF)
    val CHAT_COLOR_NAMES = listOf("Black", "Dark Blue", "Dark Green", "Dark Aqua", "Dark Red", "Dark Purple", "Gold", "Gray",
        "Dark Gray", "Blue", "Green", "Aqua", "Red", "Light Purple", "Yellow", "White")

    /** Text with & colour and style codes as a component, not italic unless asked for. */
    fun fromLegacy(s: String): MutableComponent {
        val out = Component.empty().withStyle { it.withItalic(false) }
        var style = Style.EMPTY.withItalic(false)
        val buf = StringBuilder()
        fun flush() { if (buf.isNotEmpty()) { out.append(Component.literal(buf.toString()).withStyle(style)); buf.clear() } }
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if ((c == '&' || c == '§') && i + 1 < s.length) {
                val code = s[i + 1].lowercaseChar()
                val colour = "0123456789abcdef".indexOf(code)
                val f = ChatFormatting.getByCode(code)
                if (colour >= 0 || f != null) {
                    flush()
                    style = when {
                        colour >= 0 -> Style.EMPTY.withItalic(false).withColor(CHAT_COLORS[colour])
                        f == ChatFormatting.RESET -> Style.EMPTY.withItalic(false)
                        else -> style.applyFormat(f!!)
                    }
                    i += 2; continue
                }
            }
            buf.append(c); i++
        }
        flush()
        return out
    }

    // Hooks for the mixins: each returns what the game asked for unless the item has a change for it

    @JvmStatic fun name(stack: ItemStack, original: Component): Component {
        val c = of(stack) ?: return original
        // An unnamed head is named after its skin's profile, which here is a made-up one
        if (c.name == null && (c.head != null || c.animatedHead != null) && stack.`is`(Items.PLAYER_HEAD) && !stack.components.has(DataComponents.CUSTOM_NAME))
            return Component.translatable("block.minecraft.player_head")
        val json = c.name ?: return original
        return names.getOrPut(json) { nameFromJson(json) ?: original }
    }

    @JvmStatic fun <T> component(stack: ItemStack, type: DataComponentType<*>, original: T): T {
        if (type !== DataComponents.TRIM && type !== DataComponents.PROFILE && type !== DataComponents.ENCHANTMENT_GLINT_OVERRIDE) return original
        val c = of(stack) ?: return original
        @Suppress("UNCHECKED_CAST")
        return when {
            type === DataComponents.ENCHANTMENT_GLINT_OVERRIDE -> (c.glint ?: return original) as T
            type === DataComponents.PROFILE -> {
                if (!stack.`is`(Items.PLAYER_HEAD)) return original
                (c.animatedHead?.let { animatedFrame(it) } ?: c.head?.let { profile(it) } ?: original) as T
            }
            else -> (trim(c.trimMaterial ?: return original, c.trimPattern ?: return original) ?: original) as T
        }
    }

    @JvmStatic fun dye(stack: ItemStack, original: Int): Int {
        val c = of(stack) ?: return original
        c.anim?.let { return animated(it) or 0xFF000000.toInt() }
        return (c.dye ?: return original) or 0xFF000000.toInt()
    }

    @JvmStatic fun itemModel(stack: ItemStack, original: Any?): Any? {
        if (original !is Identifier) return original
        val raw = of(stack)?.model ?: return original
        return Identifier.tryParse(raw) ?: original
    }

    @JvmStatic fun armorModel(stack: ItemStack, original: ResourceKey<EquipmentAsset>): ResourceKey<EquipmentAsset> {
        val raw = of(stack)?.armorModel ?: return original
        val id = Identifier.tryParse(raw) ?: return original
        return ResourceKey.create(EquipmentAssets.ROOT_ID, id)
    }

    /** The armor set a piece is drawn as, after any armor model override. */
    fun armorAsset(stack: ItemStack): Identifier? {
        get(uuid(stack))?.armorModel?.let { Identifier.tryParse(it) }?.let { return it }
        return stack.get(DataComponents.EQUIPPABLE)?.assetId()?.orElse(null)?.identifier()
    }

    /** Only leather (as drawn, so after an override) takes a dye on a player. */
    fun dyeable(stack: ItemStack) = armorAsset(stack) == EquipmentAssets.LEATHER.identifier()

    private val LEATHER_ITEMS = mapOf(EquipmentSlot.HEAD to "leather_helmet", EquipmentSlot.CHEST to "leather_chestplate",
        EquipmentSlot.LEGS to "leather_leggings", EquipmentSlot.FEET to "leather_boots")

    /** Draws a piece as leather (worn and in the inventory), so it can take a dye. */
    fun toLeather(stack: ItemStack) {
        val item = stack.get(DataComponents.EQUIPPABLE)?.slot()?.let { LEATHER_ITEMS[it] } ?: return
        edit(uuid(stack)) { armorModel = EquipmentAssets.LEATHER.identifier().toString(); model = "minecraft:$item" }
    }

    /** Whether a piece that isn't leather was turned into leather here. */
    fun isLeatherConversion(stack: ItemStack): Boolean {
        val own = stack.get(DataComponents.EQUIPPABLE)?.assetId()?.orElse(null)?.identifier()
        return own != EquipmentAssets.LEATHER.identifier() && dyeable(stack)
    }

    /** Puts a converted piece back to how it was, dye and all. */
    fun undoLeather(stack: ItemStack) = edit(uuid(stack)) { armorModel = null; model = null; dye = null; anim = null }

    fun isArmorSlot(stack: ItemStack) = stack.get(DataComponents.EQUIPPABLE)?.slot()?.let { it.type == EquipmentSlot.Type.HUMANOID_ARMOR } == true

    // Trims come from the server's registries, so they're rebuilt when those change

    fun trimIds(materials: Boolean): List<Identifier> {
        val reg = Minecraft.getInstance().level?.registryAccess() ?: return emptyList()
        return reg.lookupOrThrow(if (materials) Registries.TRIM_MATERIAL else Registries.TRIM_PATTERN).listElementIds()
            .map { it.identifier() }.sorted().toList()
    }

    fun trim(material: String, pattern: String): ArmorTrim? {
        val reg = Minecraft.getInstance().level?.registryAccess() ?: return null
        if (reg !== trimsFrom) { trims.clear(); trimsFrom = reg }
        return trims.getOrPut("$material|$pattern") {
            val m = reg.lookupOrThrow(Registries.TRIM_MATERIAL).get(ResourceKey.create(Registries.TRIM_MATERIAL, Identifier.parse(material))).orElse(null)
            val p = reg.lookupOrThrow(Registries.TRIM_PATTERN).get(ResourceKey.create(Registries.TRIM_PATTERN, Identifier.parse(pattern))).orElse(null)
            if (m == null || p == null) return null
            ArmorTrim(m, p)
        }
    }

    // Head skins: a texture value (base64), a textures.minecraft.net link or just the texture hash

    private val HASH = Regex("""^(?:https?://textures\.minecraft\.net/texture/)?([0-9a-fA-F]{32,})$""")

    fun textureValue(input: String): String? {
        val s = input.trim()
        HASH.find(s)?.let { m ->
            val json = """{"textures":{"SKIN":{"url":"http://textures.minecraft.net/texture/${m.groupValues[1]}"}}}"""
            return Base64.getEncoder().encodeToString(json.toByteArray())
        }
        val decoded = runCatching { String(Base64.getDecoder().decode(s)) }.getOrNull() ?: return null
        return if ("textures.minecraft.net" in decoded) s else null
    }

    fun profile(head: String): ResolvableProfile? = profiles.getOrPut(head) {
        val value = textureValue(head) ?: return null
        ResolvableProfile.createResolved(GameProfile(UUID.nameUUIDFromBytes(value.toByteArray()), "kittyhead",
            PropertyMap(ImmutableMultimap.of("textures", Property("textures", value)))))
    }

    fun animatedFrame(id: String): ResolvableProfile? {
        val head = animatedHeads[id] ?: return null
        val tick = System.currentTimeMillis() / 50
        return profile(head.frames[((tick / head.ticks) % head.frames.size).toInt()])
    }

    /** A head item showing a skin, for the editor's lists. */
    fun headStack(profile: ResolvableProfile?): ItemStack = ItemStack(Items.PLAYER_HEAD).also { if (profile != null) it.set(DataComponents.PROFILE, profile) }

    // Animated dyes fade in OkLab, which keeps the middle of a fade from going grey

    fun animated(a: Anim, nowMs: Long = System.currentTimeMillis()): Int {
        val dur = a.duration.coerceAtLeast(0.1f)
        val t = (nowMs / 1000.0 - a.delay) / dur
        val p = if (a.cycleBack) { val x = ((t % 2) + 2) % 2; if (x <= 1) x else 2 - x } else ((t % 1) + 1) % 1
        return colorAt(a.keys, p.toFloat())
    }

    fun colorAt(keys: List<Key>, p: Float): Int {
        if (keys.isEmpty()) return 0xFFFFFF
        if (keys.size == 1 || p <= keys.first().time) return keys.first().color
        for (i in 0 until keys.size - 1) {
            val a = keys[i]; val b = keys[i + 1]
            if (p <= b.time) return mix(a.color, b.color, if (b.time > a.time) (p - a.time) / (b.time - a.time) else 1f)
        }
        return keys.last().color
    }

    /** Keyframes for one of Hypixel's animated dyes: an even count of colours goes there and back again. */
    fun keysFor(colors: List<Int>): Pair<List<Key>, Boolean> {
        val cycleBack = colors.size % 2 == 0
        val used = if (cycleBack) colors.take(colors.size / 2 + 1) else colors
        val n = (used.size - 1).coerceAtLeast(1)
        val all = used.mapIndexed { i, c -> Key(c, i.toFloat() / n) }
        // Drop the keyframes a fade between their neighbours already gets close to
        val kept = arrayListOf(all.first())
        for (i in 1 until all.size - 1) {
            val a = kept.last(); val b = all[i + 1]
            val guess = mix(a.color, b.color, (all[i].time - a.time) / (b.time - a.time))
            if (channelGap(guess, all[i].color) > 10) kept += all[i]
        }
        if (all.size > 1) kept += all.last()
        return kept to cycleBack
    }

    private fun channelGap(a: Int, b: Int) = maxOf(kotlin.math.abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)),
        kotlin.math.abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)), kotlin.math.abs((a and 0xFF) - (b and 0xFF)))

    fun mix(a: Int, b: Int, t: Float): Int {
        val la = oklab(a); val lb = oklab(b)
        return rgb(FloatArray(3) { la[it] + (lb[it] - la[it]) * t })
    }

    private fun lin(c: Int): Float { val v = c / 255f; return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f) }
    private fun gam(v: Float): Int { val c = if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1 / 2.4f) - 0.055f; return (c * 255 + 0.5f).toInt().coerceIn(0, 255) }

    private fun oklab(c: Int): FloatArray {
        val r = lin((c shr 16) and 0xFF); val g = lin((c shr 8) and 0xFF); val b = lin(c and 0xFF)
        val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
        val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
        val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
        return floatArrayOf(0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s,
            1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s,
            0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s)
    }

    private fun rgb(lab: FloatArray): Int {
        val l = (lab[0] + 0.3963377774f * lab[1] + 0.2158037573f * lab[2]).pow(3)
        val m = (lab[0] - 0.1055613458f * lab[1] - 0.0638541728f * lab[2]).pow(3)
        val s = (lab[0] - 0.0894841775f * lab[1] - 1.2914855480f * lab[2]).pow(3)
        val r = 4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s
        val g = -1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s
        val b = -0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s
        return (gam(r.coerceIn(0f, 1f)) shl 16) or (gam(g.coerceIn(0f, 1f)) shl 8) or gam(b.coerceIn(0f, 1f))
    }

    // Commands (as Skyblocker's /skyblocker custom ones), all on the held item

    private fun held(): Pair<ItemStack, String>? {
        if (!enabled) { KittyMsg.send("§cItem Customization is off in the menu (Visuals)."); return null }
        val stack = Minecraft.getInstance().player?.mainHandItem ?: return null
        if (stack.isEmpty) { KittyMsg.send("§cHold the item you want to change."); return null }
        val id = uuid(stack)
        if (id.isEmpty()) { KittyMsg.send("§cThat item has no uuid, so it can't be customized."); return null }
        return stack to id
    }

    /** Armor that isn't leather becomes leather when it's dyed. */
    private fun convertForDye(stack: ItemStack): Boolean {
        if (!isArmorSlot(stack)) return false
        toLeather(stack)
        KittyMsg.send("Turned it into leather so it can be dyed.")
        return true
    }

    fun renameCommand(text: String?) {
        val (_, id) = held() ?: return
        if (text == null) { openScreen(true); return }
        edit(id) { name = nameToJson(fromLegacy(text)) }
        save(); KittyMsg.send("Item renamed")
    }

    fun dyeCommand(hexCode: String?) {
        val (stack, id) = held() ?: return
        if (!dyeable(stack) && !(hexCode != null && convertForDye(stack))) { KittyMsg.send("§cThat piece can't be dyed."); return }
        if (hexCode == null) {
            if (get(id)?.dye == null) KittyMsg.send("§cThat item has no custom dye.")
            else { edit(id) { dye = null }; save(); KittyMsg.send("Custom dye removed") }
            return
        }
        val c = hex(hexCode) ?: run { KittyMsg.send("§cNot a hex colour: $hexCode"); return }
        edit(id) { dye = c; anim = null }
        save(); KittyMsg.send("Dye set to #%06X".format(c))
    }

    fun animatedDyeCommand(args: String?) {
        val (stack, id) = held() ?: return
        if (!dyeable(stack) && !(args != null && convertForDye(stack))) { KittyMsg.send("§cThat piece can't be dyed."); return }
        if (args == null) {
            if (get(id)?.anim == null) KittyMsg.send("§cThat item has no animated dye.")
            else { edit(id) { anim = null }; save(); KittyMsg.send("Animated dye removed") }
            return
        }
        val p = args.trim().split(Regex("\\s+"))
        val a = p.getOrNull(0)?.let(::hex); val b = p.getOrNull(1)?.let(::hex)
        val duration = p.getOrNull(2)?.toFloatOrNull()?.coerceIn(0.1f, 10f)
        val back = p.getOrNull(3)?.toBooleanStrictOrNull()
        val delay = p.getOrNull(4)?.toFloatOrNull()?.coerceAtLeast(0f) ?: 0f
        if (a == null || b == null || duration == null || back == null) {
            KittyMsg.send("§cUsage: /ka custom animatedDye <hex1> <hex2> <duration 0.1-10> <cycleBack true|false> [delay]"); return
        }
        edit(id) { anim = Anim(listOf(Key(a, 0f), Key(b, 1f)), back, delay, duration); dye = null }
        save(); KittyMsg.send("Animated dye set")
    }

    fun trimCommand(material: String?, pattern: String?) {
        val (stack, id) = held() ?: return
        if (!isArmorSlot(stack)) { KittyMsg.send("§cThat isn't an armor piece."); return }
        if (material == null || pattern == null) {
            if (get(id)?.trimPattern == null) KittyMsg.send("§cThat item has no custom trim.")
            else { edit(id) { trimMaterial = null; trimPattern = null }; save(); KittyMsg.send("Custom trim removed") }
            return
        }
        val m = Identifier.tryParse(material)?.toString(); val pt = Identifier.tryParse(pattern)?.toString()
        if (m == null || pt == null || trim(m, pt) == null) { KittyMsg.send("§cUnknown trim material or pattern."); return }
        edit(id) { trimMaterial = m; trimPattern = pt }
        save(); KittyMsg.send("Trim set")
    }

    /** The little button by your player in the inventory, as Skyblocker has. */
    private class InventoryButton(private val screen: InventoryScreen) : AbstractWidget(0, 0, 10, 10, Component.literal("Customize")) {
        override fun extractWidgetRenderState(ctx: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
            val acc = screen as AbstractContainerScreenAccessor
            x = acc.`kittyaddon$leftPos`() + 63; y = acc.`kittyaddon$topPos`() + 10
            val hov = isHovered
            // A tiny painter's palette
            val wood = if (hov) 0xFFF0D9A8.toInt() else 0xC0C8B48A.toInt()
            ctx.fill(x + 1, y + 2, x + 9, y + 9, wood)
            ctx.fill(x + 2, y + 1, x + 8, y + 2, wood)
            ctx.fill(x + 2, y + 3, x + 4, y + 5, 0xFFE04848.toInt())
            ctx.fill(x + 5, y + 2, x + 7, y + 4, 0xFF48A0E0.toInt())
            ctx.fill(x + 2, y + 6, x + 4, y + 8, 0xFF58C858.toInt())
            ctx.fill(x + 6, y + 6, x + 8, y + 8, 0xFFF0C040.toInt())
            if (hov) ctx.setTooltipForNextFrame(Component.literal("Customize Your Gear"), mouseX, mouseY)
        }

        override fun onClick(click: MouseButtonEvent, doubled: Boolean) = openScreen(false)
        override fun updateWidgetNarration(output: NarrationElementOutput) {}
    }
}
