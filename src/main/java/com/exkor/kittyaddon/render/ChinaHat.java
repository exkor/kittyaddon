package com.exkor.kittyaddon.render;

import com.exkor.kittyaddon.compat.Mc;

import com.exkor.kittyaddon.config.KittyConfig;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback;
import net.minecraft.client.Minecraft;
import com.exkor.kittyaddon.features.impl.misc.CosmeticsSync;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;

/**
 * A translucent cone floating over your head (a "china hat"), drawn as a player render layer so it follows your
 * head as you look around and sneak. Solid or wireframe, any color or rainbow, optionally on other players too.
 * Only visible to you, and only in third person.
 */
public final class ChinaHat extends RenderLayer<AvatarRenderState, PlayerModel> {
	private ChinaHat(RenderLayerParent<AvatarRenderState, PlayerModel> parent) {
		super(parent);
	}

	@SuppressWarnings("unchecked")
	public static void register() {
		LivingEntityRenderLayerRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
			if (renderer instanceof AvatarRenderer<?> avatar) {
				helper.register(new ChinaHat((RenderLayerParent<AvatarRenderState, PlayerModel>) (Object) avatar));
			}
		});
	}

	@Override
	public void submit(PoseStack poseStack, SubmitNodeCollector collector, int light, AvatarRenderState state, float yRot, float xRot) {
		KittyConfig config = KittyConfig.get();
		Minecraft client = Minecraft.getInstance();
		if (state.isInvisible || client.player == null) {
			return;
		}
		boolean you = state.id == client.player.getId();
		// Another KittyAddon player's own hat, shared through Cosmetics Sync, comes before yours on everyone
		KittyConfig theirs = you ? null : CosmeticsSync.cosmetics(state.id);
		if (theirs != null) {
			// They run KittyAddon: show their own hat, or none if they turned it off ("Others" is only for players without it)
			if (!theirs.chinaHat) {
				return;
			}
			config = theirs;
		} else if (!config.chinaHat || !you && !config.chinaHatOthers) {
			return;
		}

		int segments = Mth.clamp(config.chinaHatSegments, 3, 128);
		float radius = config.chinaHatSize;
		float height = config.chinaHatHeight;
		int alpha = Mth.clamp((int) (config.chinaHatOpacity * 255), 10, 255);
		long now = Util.getMillis();

		poseStack.pushPose();
		getParentModel().head.translateAndRotate(poseStack);
		// Model space has y pointing down: the head's top is at -0.5, the hat floats just above it
		poseStack.translate(0F, -0.5F - 0.06F, 0F);
		if (config.chinaHatSpin) {
			Mc.rotate(poseStack, Axis.YP.rotationDegrees((now % 12000) / 12000F * 360F));
		}

		float[] xs = new float[segments + 1];
		float[] zs = new float[segments + 1];
		int[] colors = new int[segments + 1];
		for (int i = 0; i <= segments; i++) {
			float angle = i / (float) segments * Mth.TWO_PI;
			xs[i] = Mth.cos(angle) * radius;
			zs[i] = Mth.sin(angle) * radius;
			colors[i] = color(config, now, i / (float) segments);
		}
		int apexColor = config.chinaHatRainbow ? 0xFFFFFF : brighten(config.chinaHatColor);

		if (config.chinaHatWireframe) {
			collector.submitCustomGeometry(poseStack, RenderTypes.lines(), (pose, lines) -> {
				for (int i = 0; i < segments; i++) {
					// Brim
					line(lines, pose, xs[i], 0, zs[i], xs[i + 1], 0, zs[i + 1], colors[i], colors[i + 1], alpha);
					// Spoke up to the tip
					line(lines, pose, xs[i], 0, zs[i], 0, -height, 0, colors[i], apexColor, alpha);
				}
			});
		} else {
			collector.submitCustomGeometry(poseStack, RenderTypes.debugQuads(), (pose, quads) -> {
				for (int i = 0; i < segments; i++) {
					// Each slice is a triangle: a quad with the tip doubled
					quads.addVertex(pose, 0, -height, 0).setColor(apexColor & 0xFFFFFF | alpha << 24);
					quads.addVertex(pose, 0, -height, 0).setColor(apexColor & 0xFFFFFF | alpha << 24);
					quads.addVertex(pose, xs[i + 1], 0, zs[i + 1]).setColor(colors[i + 1] & 0xFFFFFF | alpha << 24);
					quads.addVertex(pose, xs[i], 0, zs[i]).setColor(colors[i] & 0xFFFFFF | alpha << 24);
				}
			});
			// A crisp edge around the brim
			collector.submitCustomGeometry(poseStack, RenderTypes.lines(), (pose, lines) -> {
				for (int i = 0; i < segments; i++) {
					line(lines, pose, xs[i], 0, zs[i], xs[i + 1], 0, zs[i + 1], colors[i], colors[i + 1], Math.min(255, alpha + 90));
				}
			});
		}
		poseStack.popPose();
	}

	/** The hat's color at a point around the brim (0..1): fixed, or a rainbow that runs around it and cycles. */
	private static int color(KittyConfig config, long now, float around) {
		if (!config.chinaHatRainbow) {
			return config.chinaHatColor;
		}
		float period = Math.max(config.rainbowSeconds, 0.5F) * 1000F;
		float hue = ((now % (long) period) / period + around) % 1F;
		return Mth.hsvToRgb(hue, 0.75F, 1F);
	}

	/** The tip is a lighter shade of the hat color, so the cone reads as 3D. */
	private static int brighten(int rgb) {
		int r = Math.min(255, (rgb >> 16 & 0xFF) + 70);
		int g = Math.min(255, (rgb >> 8 & 0xFF) + 70);
		int b = Math.min(255, (rgb & 0xFF) + 70);
		return r << 16 | g << 8 | b;
	}

	private static void line(VertexConsumer lines, PoseStack.Pose pose, float x1, float y1, float z1, float x2, float y2, float z2,
			int from, int to, int alpha) {
		float dx = x2 - x1;
		float dy = y2 - y1;
		float dz = z2 - z1;
		float length = Mth.sqrt(dx * dx + dy * dy + dz * dz);
		if (length < 1.0E-5F) {
			return;
		}
		dx /= length;
		dy /= length;
		dz /= length;
		lines.addVertex(pose, x1, y1, z1).setColor(from & 0xFFFFFF | alpha << 24).setNormal(pose, dx, dy, dz).setLineWidth(2F);
		lines.addVertex(pose, x2, y2, z2).setColor(to & 0xFFFFFF | alpha << 24).setNormal(pose, dx, dy, dz).setLineWidth(2F);
	}
}
