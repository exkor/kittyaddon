package com.exkor.kittyaddon.mixin;

import com.exkor.kittyaddon.features.Features;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lets features mute sounds the client plays itself (Garden hoe sounds). */
@Mixin(SoundManager.class)
public class SoundManagerMixin {
	@Inject(method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;",
			at = @At("HEAD"), cancellable = true)
	private void kittyaddon$mute(SoundInstance instance, CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
		try {
			if (Features.muteSound(instance)) {
				cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
			}
		} catch (Throwable t) {
			com.exkor.kittyaddon.KittyAddon.LOGGER.warn("Sound filter failed", t);
		}
	}
}
