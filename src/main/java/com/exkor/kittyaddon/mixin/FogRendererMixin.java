package com.exkor.kittyaddon.mixin;

import com.exkor.kittyaddon.render.Environment;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fog tint. */
@Mixin(FogRenderer.class)
public class FogRendererMixin {
	@Inject(method = "computeFogColor", at = @At("TAIL"))
	private void kittyaddon$tint(Camera camera, float partialTick, ClientLevel level, int renderDistance, float darken,
			Vector4f color, CallbackInfo ci) {
		Environment.fogColor(color);
	}
}
