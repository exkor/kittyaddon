package com.exkor.kittyaddon.compat

import com.exkor.kittyaddon.utils.Utils.send
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.block.entity.SignBlockEntity
import net.minecraft.world.phys.Vec3

fun ClientboundMoveEntityPacket.hasHorizontalMove() = positionDelta.hasDeltaX() || positionDelta.hasDeltaZ()

fun ClientboundMoveEntityPacket.decodePosition(entity: Entity): Vec3 = positionDelta.decode(entity.positionCodec).endPosition()

val ClientboundEntityPositionSyncPacket.syncedPosition: Vec3 get() = position.endPosition()

val ClientboundLevelParticlesPacket.hasNoSpeed get() = xMaxSpeed == 0f && yMaxSpeed == 0f && zMaxSpeed == 0f

val ClientboundLevelParticlesPacket.overridesLimiter get() = overrideLimiter

fun SignBlockEntity.frontLine(index: Int): String = getText(net.minecraft.world.level.block.entity.SignTextSlot.FRONT).getMessages(false)[index].string

fun signUpdatePacket(pos: BlockPos, lines: List<String>) = ServerboundSignUpdatePacket(pos, lines, net.minecraft.world.level.block.entity.SignTextSlot.FRONT)

fun acceptTeleport(id: Int, x: Double, y: Double, z: Double, yaw: Float, pitch: Float) {
    ServerboundAcceptTeleportationPacket(id, x, y, z, yaw, pitch).send()
}
