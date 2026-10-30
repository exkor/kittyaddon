package com.exkor.kittyaddon.mixin.version;

import com.exkor.kittyaddon.render.Environment;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sky tint (26.2 keeps the sky color as packed ARGB). */
@Mixin(SkyRenderer.class)
public class SkyRendererMixin {
	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void kittyaddon$tint(ClientLevel level, float partialTick, Camera camera, SkyRenderState state, CallbackInfo ci) {
		int argb = state.skyColor;
		Vector3fc tinted = Environment.skyColor(new Vector3f((argb >> 16 & 0xFF) / 255F, (argb >> 8 & 0xFF) / 255F, (argb & 0xFF) / 255F));
		state.skyColor = argb & 0xFF000000 | Math.round(tinted.x() * 255) << 16 | Math.round(tinted.y() * 255) << 8 | Math.round(tinted.z() * 255);
	}
}
