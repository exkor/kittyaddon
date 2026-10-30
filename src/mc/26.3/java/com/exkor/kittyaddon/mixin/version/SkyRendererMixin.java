package com.exkor.kittyaddon.mixin.version;

import com.exkor.kittyaddon.render.Environment;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sky tint. */
@Mixin(SkyRenderer.class)
public class SkyRendererMixin {
	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void kittyaddon$tint(ClientLevel level, float partialTick, Camera camera, SkyRenderState state, CallbackInfo ci) {
		state.skyColor = Environment.skyColor(state.skyColor);
	}
}
