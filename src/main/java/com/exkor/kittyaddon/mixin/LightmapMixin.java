package com.exkor.kittyaddon.mixin;

import com.exkor.kittyaddon.render.Environment;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fullbright: the lightmap as if you had night vision. */
@Mixin(LightmapRenderStateExtractor.class)
public class LightmapMixin {
	@Inject(method = "extract", at = @At("RETURN"))
	private void kittyaddon$fullbright(LightmapRenderState state, float partialTick, CallbackInfo ci) {
		if (Environment.fullbright()) {
			state.nightVisionEffectIntensity = 1F;
			if (state.nightVisionColor == null) {
				state.nightVisionColor = new Vector3f(1F, 1F, 1F);
			}
			state.needsUpdate = true;
		}
	}
}
