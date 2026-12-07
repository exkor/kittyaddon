package com.exkor.kittyaddon.utils

import com.exkor.kittyaddon.compat.swingMainHand
import com.exkor.kittyaddon.event.EventBus.register
import com.exkor.kittyaddon.event.impl.ContainerFullyOpenedEvent
import com.exkor.kittyaddon.features.Shortcuts
import com.exkor.kittyaddon.init.types.ISelfInit
import com.exkor.kittyaddon.mixin.hooks.IKeyMapping
import com.exkor.kittyaddon.mixin.hooks.ILocalPlayer
import com.exkor.kittyaddon.ui.utils.Animation.Companion.easeInOutCubic
import com.exkor.kittyaddon.utils.ActionUtils.waitTicks
import com.exkor.kittyaddon.utils.ChatUtils.formattedText
import com.exkor.kittyaddon.utils.ChatUtils.modMessage
import com.exkor.kittyaddon.utils.ChatUtils.unformattedText
import com.exkor.kittyaddon.utils.MathUtils.interpolateYaw
import com.exkor.kittyaddon.utils.MathUtils.lerp
import com.exkor.kittyaddon.utils.Utils.send
import com.exkor.kittyaddon.utils.items.ItemUtils.skyblockId
import kotlinx.coroutines.delay
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.DROP_ITEM
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.*
import kotlin.math.abs
import kotlin.math.min

object PlayerUtils: ISelfInit, Shortcuts {
    val LocalPlayer.serverYaw get() = (this as ILocalPlayer).serverYaw
    val LocalPlayer.serverPitch get() = (this as ILocalPlayer).serverPitch

    fun swingArm() {
        player.swingMainHand()
    }

    fun toggleSneak(bl: Boolean) {
        mc.options.keyShift.isDown = bl
    }

    fun leftClick() {
        val key = mc.options.keyAttack
        key.isDown = true
        (key as IKeyMapping).clickCount += 1
        key.isDown = false
    }

    fun rightClick() {
        val key = mc.options.keyUse
        key.isDown = true
        (key as IKeyMapping).clickCount += 1
        key.isDown = false
    }

    fun getSelectionBlock(): BlockPos? {
        val hit = mc.hitResult ?: return null
        if (hit.type != HitResult.Type.BLOCK) return null
        return (hit as BlockHitResult).blockPos
    }

    fun useDungeonClassAbility(ult: Boolean) {
        val action = if (ult) DROP_ITEM else DROP_ALL_ITEMS
        ServerboundPlayerActionPacket(action, BlockPos.ZERO, Direction.DOWN).send()
    }

    fun rotate(yaw_: Float, pitch_: Float) {
        var yaw = player.yRot + MathUtils.normalizeYaw(yaw_ - player.yRot)
        var pitch = player.xRot + MathUtils.normalizePitch(pitch_ - player.xRot)

        val rotations = MathUtils.Rotation(yaw, pitch)
        val lastRotations = MathUtils.Rotation(player.yRot, player.xRot)

        val fixedRotations = MathUtils.fixRot(rotations, lastRotations)

        yaw = fixedRotations.yaw
        pitch = fixedRotations.pitch

        pitch = MathUtils.normalizePitch(pitch)

        player.yRot = yaw
        player.xRot = pitch

        player.yHeadRot = player.yRot
        player.yBodyRot = player.yRot

        player.forceSetRotation(yaw, false, pitch, false)
    }

    fun getHotbarSlot(i: Int): ItemStack? {
        if (! Inventory.isHotbarSlot(i)) return null
        return player.inventory.getItem(i)
    }

    fun findHotbarSlot(predicate: (ItemStack) -> Boolean): Int? {
        return (0 .. 8).firstOrNull { idx ->
            val stack = getHotbarSlot(idx) ?: return@firstOrNull false
            if (stack.isEmpty) return@firstOrNull false
            predicate(stack)
        }
    }

    fun getArmor() = listOf(EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD).map(player::getItemBySlot)

    suspend fun rotateSmoothly(rot: MathUtils.Rotation, time: Long, block: suspend () -> Unit = {}) {
        val currentYaw = MathUtils.normalizeYaw(player.yRot)
        val currentPitch = MathUtils.normalizePitch(player.xRot)
        val targetYaw = MathUtils.normalizeYaw(rot.yaw)
        val targetPitch = MathUtils.normalizePitch(rot.pitch)
        val tolerance = 1f

        if (abs(currentYaw - targetYaw) <= tolerance && abs(currentPitch - targetPitch) <= tolerance) return block()

        val startTime = System.currentTimeMillis()

        while (true) {
            val elapsed = System.currentTimeMillis() - startTime
            val progress = if (time <= 0) 1.0 else min(elapsed.toDouble() / time, 1.0)
            val easedProgress = easeInOutCubic(progress).toFloat()

            val newYaw = interpolateYaw(currentYaw, targetYaw, easedProgress)
            val newPitch = lerp(currentPitch, targetPitch, easedProgress).toFloat()

            rotate(newYaw, newPitch)

            if (progress >= 1.0) {
                block()
                break
            }

            delay(1)
        }
    }

    suspend fun rotateSmoothly(target: Vec3, time: Long, block: suspend () -> Unit = {}) {
        val rot = MathUtils.calcYawPitch(target)
        rotateSmoothly(rot, time, block)
    }


    private var awaiting4EQ = emptyList<String>()

    suspend fun changeMaskAction() = quickSwapAction("SPIRIT_MASK", "BONZO_MASK")
    suspend fun quickSwapAction(vararg itemIDs: String) {
        ChatUtils.sendMessage("/stats")
        awaiting4EQ = itemIDs.toList()
        ThreadUtils.setTimeout(5000) { awaiting4EQ = emptyList() }

        while (awaiting4EQ.isNotEmpty()) delay(50)
    }

    fun swapToSlot(slot: Int) {
        if (! Inventory.isHotbarSlot(slot)) return
        if (player.inventory.selectedSlot == slot) return
        modMessage("swapped to hotbar Slot $slot (${player.inventory.getSlot(slot)?.get()?.hoverName?.formattedText}&r)")
        player.inventory.selectedSlot = slot
    }

    private val rodSwapBlacklist = setOf("SOUL_WHIP", "FLAMING_FLAY", "GRAPPLING_HOOK")

    suspend fun rodSwap() {
        val found = findHotbarSlot { it.item == Items.FISHING_ROD && it.skyblockId !in rodSwapBlacklist } ?: return modMessage("&cNo Fishing Rod found in hotbar!")
        val prev = player.inventory.selectedSlot
        val hold = mc.options.keyUse.isDown

        swapToSlot(found)
        waitTicks(2, ::rightClick)
        waitTicks(2) { swapToSlot(prev) }
        delay(100)

        mc.options.keyUse.isDown = hold
    }

    override fun init() {
        register<ContainerFullyOpenedEvent> {
            when (event.title.unformattedText.lowercase().trim()) {
                "stats & equipment" if awaiting4EQ.isNotEmpty() -> Scheduler.schedule(350) {
                    val con = player.containerMenu.slots
                    val item = con.filter { it.index in con.size - 36 until con.size }.find { slot ->
                        awaiting4EQ.any(slot.item.skyblockId::contains)
                    } ?: run {
                        player.closeContainer()
                        return@schedule modMessage("&cCould not find any of the items. ${awaiting4EQ.joinToString(", ")}")
                    }

                    GuiUtils.clickSlot(item.index, GuiUtils.ButtonType.LEFT)
                    awaiting4EQ = emptyList()
                    player.closeContainer()
                }

            }
        }
    }
}