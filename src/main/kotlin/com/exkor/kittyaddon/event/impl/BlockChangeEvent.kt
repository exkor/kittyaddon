package com.exkor.kittyaddon.event.impl

import com.exkor.kittyaddon.event.Event
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.state.BlockState

class BlockChangeEvent(val pos: BlockPos, val newState: BlockState, val oldState: BlockState): Event() {
    val newBlock = newState.block
    val oldBlock = oldState.block
}