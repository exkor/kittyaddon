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

fun ClientboundMoveEntityPacket.hasHorizontalMove() = xa != 0.toShort() || za != 0.toShort()

fun ClientboundMoveEntityPacket.decodePosition(entity: Entity): Vec3 = entity.positionCodec.decode(xa.toLong(), ya.toLong(), za.toLong())

val ClientboundEntityPositionSyncPacket.syncedPosition: Vec3 get() = values.position()

val ClientboundLevelParticlesPacket.hasNoSpeed get() = maxSpeed == 0f

val ClientboundLevelParticlesPacket.overridesLimiter get() = isOverrideLimiter

fun SignBlockEntity.frontLine(index: Int): String = frontText.getMessage(index, false).string

fun signUpdatePacket(pos: BlockPos, lines: List<String>) = ServerboundSignUpdatePacket(pos, true, lines[0], lines[1], lines[2], lines[3])

fun acceptTeleport(id: Int, x: Double, y: Double, z: Double, yaw: Float, pitch: Float) {
    ServerboundAcceptTeleportationPacket(id).send()
    net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.PosRot(x, y, z, yaw, pitch, false, false).send()
}
