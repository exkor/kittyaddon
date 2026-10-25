package com.exkor.kittyaddon.mixin;

import com.exkor.kittyaddon.skyblock.SlayerMobs;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Colors the glowing outline: pink for your boss, aqua for minibosses. */
@Mixin(Entity.class)
public class EntityMixin {
	@Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
	private void kittyaddon$outlineColor(CallbackInfoReturnable<Integer> cir) {
		int color = SlayerMobs.outlineColor((Entity) (Object) this);
		if (color != -1) {
			cir.setReturnValue(color);
		}
	}
}
