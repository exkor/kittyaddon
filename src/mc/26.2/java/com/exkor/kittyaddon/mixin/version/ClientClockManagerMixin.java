package com.exkor.kittyaddon.mixin.version;

import com.exkor.kittyaddon.render.Environment;
import net.minecraft.client.ClientClockManager;
import net.minecraft.core.Holder;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Time changer: the overworld clock (which drives the sky, sun and light) reads the chosen time of day. */
@Mixin(ClientClockManager.class)
public class ClientClockManagerMixin {
	@Inject(method = "getTotalTicks", at = @At("RETURN"), cancellable = true)
	private void kittyaddon$time(Holder<WorldClock> clock, CallbackInfoReturnable<Long> cir) {
		if (clock.is(WorldClocks.OVERWORLD)) {
			cir.setReturnValue(Environment.clockTicks(cir.getReturnValueJ()));
		}
	}
}
