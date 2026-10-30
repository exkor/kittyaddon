package com.exkor.kittyaddon.mixin;

import com.exkor.kittyaddon.compat.Mc;

import com.exkor.kittyaddon.animation.ScreenShake;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Shakes the camera for big drops, next to where vanilla tilts it when you take damage. */
@Mixin(GameRenderer.class)
public class GameRendererMixin {
	@Inject(method = "bobHurt", at = @At("TAIL"))
	private void kittyaddon$shake(CameraRenderState camera, PoseStack poseStack, CallbackInfo ci) {
		if (ScreenShake.current() <= 0F) {
			return;
		}
		poseStack.translate(ScreenShake.offsetX(), ScreenShake.offsetY(), 0F);
		Mc.rotate(poseStack, Axis.ZP.rotationDegrees(ScreenShake.roll()));
	}
}
