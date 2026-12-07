package com.exkor.kittyaddon.features.garden

import com.exkor.kittyaddon.event.EventBus
import com.exkor.kittyaddon.event.impl.RenderWorldEvent
import com.exkor.kittyaddon.features.FmConfig
import com.exkor.kittyaddon.features.KittyMsg
import com.exkor.kittyaddon.features.RenderUtils
import com.exkor.kittyaddon.features.RenderingEvents
import com.exkor.kittyaddon.features.garden.GreenhouseLayouts.SIZE
import com.google.common.collect.ImmutableMultimap
import com.mojang.authlib.GameProfile
import com.mojang.authlib.properties.Property
import com.mojang.authlib.properties.PropertyMap
import com.mojang.blaze3d.vertex.PoseStack
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.model.`object`.skull.SkullModelBase
import net.minecraft.client.renderer.Sheets
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.SkullBlockRenderer
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.util.LightCoordsUtil
import net.minecraft.util.RandomSource
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.item.component.ResolvableProfile
import net.minecraft.world.level.block.CropBlock
import net.minecraft.world.level.block.NetherWartBlock
import net.minecraft.world.level.block.SkullBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.UUID
import com.exkor.kittyaddon.features.garden.GardenSettings as S

/**
 * Greenhouse layout preview (as Skyblocker has it): /ka greenhouse paste with a SkyMutations or SkyShards link copied
 * (or given) shows the layout on the greenhouse plot you're standing in. Missing crops are drawn as see-through ghosts,
 * wrong ones are outlined red and the spots the mutation should grow on green. It stays until cleared, also over relogs.
 */
object Greenhouse {
    // The greenhouse is 10x10 on farmland at y=73, 43 blocks in from the plot's north west corner
    private const val FLOOR_Y = 73
    private const val PLOT = 96
    private const val INSET = 43
    // Armor stands Hypixel puts on a crop that aren't the crop itself
    private val IGNORED_STANDS = setOf("PlantboyRoots", "godseedPillar")

    private var target: Array<IntArray>? = null
    private var corner: BlockPos? = null
    private val current = Array(SIZE) { IntArray(SIZE) }
    private var tick = 0
    private var skull: SkullModelBase? = null
    private val profiles = HashMap<Int, ResolvableProfile>()
    private val parts = HashMap<BlockState, List<BlockStateModelPart>>()

    fun init() {
        ClientTickEvents.END_CLIENT_TICK.register { mc ->
            if (target == null && S.gardenGreenhouseGrid.isNotEmpty()) load()
            if (tick++ % 10 == 0 && active() && inPlot(mc)) scan(mc)
        }
        EventBus.register<RenderWorldEvent> { if (active() && inPlot(Minecraft.getInstance())) renderGhosts(event.ctx.collector, event.ctx.camera.pos) }
        RenderingEvents.GIZMO.register { _ -> if (active() && inPlot(Minecraft.getInstance())) renderOutlines() }
        Garden.hud("Greenhouse Items", "garden_greenhouse_items", 150, 60,
            { S.gardenGreenhouseHudX }, { S.gardenGreenhouseHudX = it }, { S.gardenGreenhouseHudY }, { S.gardenGreenhouseHudY = it },
            { S.gardenGreenhouseHudScale }, { S.gardenGreenhouseHudScale = it },
            { S.gardenGreenhouseHud && active() }, { S.gardenGreenhouseHud }) { itemsNeeded() }
    }

    // Fire and dead plants aren't items you carry, so there's nothing to count for them
    private val NOT_ITEMS = setOf(GreenhouseCrops.FIRE, GreenhouseCrops.DEAD_PLANT)

    /**
     * What the layout still needs: each crop missing from its spots, counted once per plant (a 2x2 crop's four cells
     * are one plant), with how many of it are in your inventory. What's already planted right doesn't count.
     */
    private fun itemsNeeded(): List<String> {
        val t = target ?: return emptyList()
        val missingCells = LinkedHashMap<Int, Int>()
        for (x in 0 until SIZE) for (z in 0 until SIZE) {
            val want = t[x][z]
            if (want > 0 && !matches(want, current[x][z])) missingCells.merge(want, 1, Int::plus)
        }
        if (missingCells.isEmpty()) return listOf("§a§lGreenhouse §7- everything's planted")
        val inv = Minecraft.getInstance().player?.inventory
        val have = HashMap<String, Int>()
        if (inv != null) for (i in 0 until inv.containerSize) {
            val stack = inv.getItem(i)
            if (!stack.isEmpty) have.merge(Garden.strip(stack.hoverName.string).trim().lowercase(), stack.count, Int::plus)
        }
        val lines = mutableListOf("§a§lGreenhouse Items")
        for ((id, cells) in missingCells.entries.sortedByDescending { it.value }) {
            val crop = GreenhouseCrops.BY_ID[id] ?: continue
            val n = GreenhouseCrops.size(id)
            val need = (cells + n * n - 1) / (n * n)
            if (id in NOT_ITEMS) { lines += "§f${need}x\t§7${crop.name}"; continue }
            val got = have[crop.name.lowercase()] ?: 0
            val color = if (got >= need) "§a" else "§c"
            lines += "§f${need}x\t§7${crop.name} $color($got)"
        }
        return lines
    }

    private fun active() = S.gardenGreenhouse && target != null && corner != null && Garden.inGarden()

    private fun load() {
        target = GreenhouseLayouts.deserialize(S.gardenGreenhouseGrid) ?: run { S.gardenGreenhouseGrid = ""; return }
        corner = BlockPos(S.gardenGreenhouseX, FLOOR_Y, S.gardenGreenhouseZ)
    }

    private fun save() {
        val t = target
        val c = corner
        S.gardenGreenhouseGrid = if (t == null || c == null) "" else GreenhouseLayouts.serialize(t)
        S.gardenGreenhouseX = c?.x ?: 0
        S.gardenGreenhouseZ = c?.z ?: 0
        FmConfig.save()
    }

    // Commands

    /** Pastes [link] (or a preset's name), or the clipboard when it's null, onto the greenhouse you're standing in. */
    fun paste(link: String?): Int {
        val mc = Minecraft.getInstance()
        val p = mc.player ?: return 1
        if (!S.gardenGreenhouse) { KittyMsg.send("§cGreenhouse Layout is off in the menu (Garden)."); return 1 }
        if (!Garden.inGarden()) { KittyMsg.send("§cYou need to be in your Garden."); return 1 }
        val text = link?.let { preset(it) ?: it } ?: mc.keyboardHandler.clipboard
        val grid = GreenhouseLayouts.decode(text)
        if (grid == null) {
            KittyMsg.send("§cThat isn't a SkyMutations or SkyShards layout link" + if (link == null) " (copy one, or put it after the command)." else ".")
            return 1
        }
        val plotX = Math.floorDiv(p.blockX + 240, PLOT) * PLOT - 240
        val plotZ = Math.floorDiv(p.blockZ + 240, PLOT) * PLOT - 240
        val box = AABB(plotX.toDouble(), 60.0, plotZ.toDouble(), plotX + PLOT.toDouble(), 90.0, plotZ + PLOT.toDouble())
        if (mc.level?.getEntities(null, box)?.none { it.customName?.string?.contains("Carpenter") == true } != false) {
            KittyMsg.send("§cStand in a greenhouse plot (the one with the Carpenter) to paste a layout.")
            return 1
        }
        target = grid
        corner = BlockPos(plotX + INSET, FLOOR_Y, plotZ + INSET)
        save()
        scan(mc)
        KittyMsg.send("Greenhouse layout pasted · §7/ka greenhouse rotate|mirror|clear")
        return 1
    }

    // Presets: layout links saved under a name, like Skyblocker's

    fun presets(): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        for (line in S.gardenGreenhousePresets.split('\n')) {
            val name = line.substringBefore('\t').trim()
            val link = line.substringAfter('\t', "").trim()
            if (name.isNotEmpty() && link.isNotEmpty()) out[name] = link
        }
        return out
    }

    fun savePresets(presets: Map<String, String>) {
        S.gardenGreenhousePresets = presets.entries.joinToString("\n") { (name, link) ->
            name.replace(Regex("[\t\n]"), " ").trim() + "\t" + link.replace(Regex("\\s"), "")
        }
        FmConfig.save()
    }

    private fun preset(name: String): String? = presets().entries.firstOrNull { it.key.equals(name.trim(), true) }?.value

    fun clear(): Int {
        target = null
        corner = null
        save()
        KittyMsg.send("Greenhouse layout cleared")
        return 1
    }

    fun rotate(left: Boolean): Int = transform { GreenhouseLayouts.rotate(it, left) }

    fun mirror(): Int = transform { GreenhouseLayouts.mirror(it) }

    private fun transform(f: (Array<IntArray>) -> Array<IntArray>): Int {
        val t = target ?: run { KittyMsg.send("§cNo greenhouse layout pasted."); return 1 }
        target = f(t)
        save()
        return 1
    }

    // Reading what's planted

    private fun inPlot(mc: Minecraft): Boolean {
        val p = mc.player ?: return false
        val c = corner ?: return false
        return p.x >= c.x - INSET && p.x <= c.x - INSET + PLOT && p.z >= c.z - INSET && p.z <= c.z - INSET + PLOT
    }

    private fun scan(mc: Minecraft) {
        val level = mc.level ?: return
        val c = corner ?: return
        for (row in current) row.fill(0)
        val area = AABB(c.x - 1.0, FLOOR_Y.toDouble(), c.z - 1.0, c.x + SIZE + 1.0, FLOOR_Y + 7.0, c.z + SIZE + 1.0)
        for (stand in level.getEntitiesOfClass(ArmorStand::class.java, area) { true }) {
            val head = stand.getItemBySlot(EquipmentSlot.HEAD)
            if (head.isEmpty) continue
            val name = head.hoverName.string
            if (IGNORED_STANDS.any { name.contains(it) }) continue
            val crop = GreenhouseCrops.ALL.firstOrNull { it.head != null && name.contains(it.standName) }
                ?: head.get(DataComponents.PROFILE)?.partialProfile()?.properties()?.get("textures")?.firstOrNull()?.let { GreenhouseCrops.byTexture(it.value()) }
                ?: continue
            mark(crop.id, stand.x - c.x, stand.z - c.z)
        }
        // Crops without a stand are plain blocks on the farmland
        for (x in 0 until SIZE) for (z in 0 until SIZE) {
            if (current[x][z] != 0) continue
            val block = level.getBlockState(BlockPos(c.x + x, FLOOR_Y + 1, c.z + z)).block
            current[x][z] = GreenhouseCrops.ALL.firstOrNull { it.block === block }?.id ?: 0
        }
    }

    // Fills the cells a crop's stand covers, given the stand's position in the greenhouse
    private fun mark(id: Int, x: Double, z: Double) {
        val cx = Math.floor(x).toInt()
        val cz = Math.floor(z).toInt()
        val (x0, z0, n) = when (GreenhouseCrops.size(id)) {
            // Snoozling's stand is on the south middle cell of its 3x3
            3 -> if (id == GreenhouseCrops.SNOOZLING) Triple(cx - 1, cz - 2, 3) else Triple(cx - 1, cz - 1, 3)
            // 2x2 crops have theirs in the middle, where the four cells meet
            2 -> Triple(Math.round(x).toInt() - 1, Math.round(z).toInt() - 1, 2)
            else -> Triple(cx, cz, 1)
        }
        for (dx in 0 until n) for (dz in 0 until n) {
            val gx = x0 + dx
            val gz = z0 + dz
            if (gx in 0 until SIZE && gz in 0 until SIZE) current[gx][gz] = id
        }
    }

    private fun matches(want: Int, have: Int) = want == have ||
        (want == GreenhouseCrops.BROWN_MUSHROOM || want == GreenhouseCrops.RED_MUSHROOM) && (have == GreenhouseCrops.BROWN_MUSHROOM || have == GreenhouseCrops.RED_MUSHROOM)

    // Drawing

    private fun renderOutlines() {
        val t = target ?: return
        val c = corner ?: return
        val y = FLOOR_Y + 1.0
        for (x in 0 until SIZE) for (z in 0 until SIZE) {
            val want = t[x][z]
            val have = current[x][z]
            // An empty mutation spot is right, but still marked
            if (want == -1 || want != 0 && matches(want, have)) continue
            val bx = c.x + x.toDouble()
            val bz = c.z + z.toDouble()
            when {
                // Something planted where it shouldn't be: the wrong crop, or anything on a mutation spot
                have != 0 -> RenderUtils.gizmoBox(AABB(bx, y, bz, bx + 1, y + 1, bz + 1), withAlpha(S.gardenGreenhouseWrongColor, 50), S.gardenGreenhouseWrongColor, true)
                want == 0 && S.gardenGreenhouseSpots ->
                    RenderUtils.gizmoBox(AABB(bx, y - 0.05, bz, bx + 1, y + 0.1, bz + 1), withAlpha(S.gardenGreenhouseSpotColor, 60), S.gardenGreenhouseSpotColor, false)
            }
        }
    }

    private fun renderGhosts(collector: SubmitNodeCollector, cam: Vec3) {
        val t = target ?: return
        val c = corner ?: return
        val mc = Minecraft.getInstance()
        for (x in 0 until SIZE) for (z in 0 until SIZE) {
            val want = t[x][z]
            if (want <= 0 || current[x][z] != 0) continue
            val crop = GreenhouseCrops.BY_ID[want] ?: continue
            val n = GreenhouseCrops.size(want)
            // A crop wider than a cell is drawn once, from its north west cell
            if (n > 1 && (x > 0 && t[x - 1][z] == want || z > 0 && t[x][z - 1] == want)) continue
            val ps = PoseStack()
            ps.translate(c.x + x - cam.x, FLOOR_Y + 1 - cam.y, c.z + z - cam.z)
            if (crop.head != null) {
                val model = skull ?: SkullBlockRenderer.createModel(mc.entityModels, SkullBlock.Types.PLAYER)?.also { skull = it } ?: continue
                val skin = mc.playerSkinRenderCache().getOrDefault(profile(crop)).playerSkin().body().texturePath()
                if (n > 1) ps.scale(n.toFloat(), n.toFloat(), n.toFloat())
                ps.mulPose(SkullBlockRenderer.TRANSFORMATIONS.freeTransformations(0))
                collector.submitModel(model, SkullModelBase.State(), ps, RenderTypes.entityTranslucent(skin), LightCoordsUtil.FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY, withAlpha(-1, S.gardenGreenhouseOpacity * 255 / 100), null, 0, null)
            } else {
                val state = ghostState(crop) ?: continue
                collector.submitBlockModel(ps, Sheets.translucentBlockItemSheet(), partsOf(state), IntArray(0), LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0)
            }
        }
    }

    private fun profile(crop: GreenhouseCrops.Crop): ResolvableProfile = profiles.getOrPut(crop.id) {
        val props = PropertyMap(ImmutableMultimap.of("textures", Property("textures", crop.head!!)))
        ResolvableProfile.createResolved(GameProfile(UUID.nameUUIDFromBytes(("greenhouse" + crop.id).toByteArray()), "kittyghouse", props))
    }

    // Fully grown, so it reads as the crop
    private fun ghostState(crop: GreenhouseCrops.Crop): BlockState? {
        val state = crop.block?.defaultBlockState() ?: return null
        return when (val b = crop.block) {
            is CropBlock -> b.getStateForAge(b.maxAge)
            is NetherWartBlock -> state.setValue(NetherWartBlock.AGE, 3)
            else -> state
        }
    }

    private fun partsOf(state: BlockState) = parts.getOrPut(state) {
        ArrayList<BlockStateModelPart>().also { Minecraft.getInstance().modelManager.blockStateModelSet.get(state).collectParts(RandomSource.create(42L), it) }
    }

    private fun withAlpha(argb: Int, alpha: Int) = (argb and 0xFFFFFF) or (alpha.coerceIn(0, 255) shl 24)
}
