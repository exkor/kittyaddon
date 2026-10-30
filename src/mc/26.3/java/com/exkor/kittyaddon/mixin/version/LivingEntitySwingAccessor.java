package com.exkor.kittyaddon.mixin.version;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 26.3 keeps the arm swing in a private state object. */
@Mixin(LivingEntity.class)
public interface LivingEntitySwingAccessor {
	@Accessor("swingState")
	LivingEntity.SwingState kittyaddon$swingState();
}
