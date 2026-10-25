package com.exkor.kittyaddon.mixin;

import com.exkor.kittyaddon.render.Environment;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Weather override: clear, rain or thunder, only for the client's own world (never the singleplayer server's). */
@Mixin(Level.class)
public class LevelMixin {
	@Inject(method = "getRainLevel", at = @At("HEAD"), cancellable = true)
	private void kittyaddon$rain(float partialTick, CallbackInfoReturnable<Float> cir) {
		if ((Object) this instanceof ClientLevel) {
			float rain = Environment.rainLevel();
			if (rain >= 0) {
				cir.setReturnValue(rain);
			}
		}
	}

	@Inject(method = "getThunderLevel", at = @At("HEAD"), cancellable = true)
	private void kittyaddon$thunder(float partialTick, CallbackInfoReturnable<Float> cir) {
		if ((Object) this instanceof ClientLevel) {
			float thunder = Environment.thunderLevel();
			if (thunder >= 0) {
				cir.setReturnValue(thunder);
			}
		}
	}
}
