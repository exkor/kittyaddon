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

/** Time changer, part 1: remembers which clock instance is the overworld's (it drives the sky, sun and light). */
@Mixin(ClientClockManager.class)
public class ClientClockManagerMixin {
	@Inject(method = "getInstance(Lnet/minecraft/core/Holder;)Lnet/minecraft/client/ClientClockManager$ClientClockInstance;",
			at = @At("RETURN"))
	private void kittyaddon$overworld(Holder<WorldClock> clock, CallbackInfoReturnable<ClientClockManager.ClientClockInstance> cir) {
		if (clock.is(WorldClocks.OVERWORLD)) {
			Environment.markOverworldClock(cir.getReturnValue());
		}
	}
}
