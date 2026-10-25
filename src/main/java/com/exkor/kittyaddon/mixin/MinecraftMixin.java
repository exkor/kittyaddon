package com.exkor.kittyaddon.mixin;

import com.exkor.kittyaddon.skyblock.SlayerMobs;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Makes your slayer boss and nearby minibosses glow. */
@Mixin(Minecraft.class)
public class MinecraftMixin {
	@Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
	private void kittyaddon$glow(Entity entity, CallbackInfoReturnable<Boolean> cir) {
		if (SlayerMobs.outlineColor(entity) != -1) {
			cir.setReturnValue(true);
		}
	}
}
