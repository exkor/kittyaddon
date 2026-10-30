package com.exkor.kittyaddon.mixin.version;

import com.exkor.kittyaddon.render.Environment;
import net.minecraft.client.ClientClockManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Time changer, part 2: the overworld clock reads the chosen time of day. */
@Mixin(ClientClockManager.ClientClockInstance.class)
public class ClientClockInstanceMixin {
	@Inject(method = "totalTicks", at = @At("RETURN"), cancellable = true)
	private void kittyaddon$time(CallbackInfoReturnable<Long> cir) {
		if (Environment.isOverworldClock(this)) {
			cir.setReturnValue(Environment.clockTicks(cir.getReturnValueJ()));
		}
	}
}
