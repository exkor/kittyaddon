package com.exkor.kittyaddon.render;

import com.exkor.kittyaddon.compat.Mc;

import java.util.concurrent.ThreadLocalRandom;

import com.exkor.kittyaddon.animation.DropTier;
import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.kitty.KittySprite;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;

/**
 * Cosmetics on your character, only visible to you: a halo, cat ears, wings, a glowing ring at your feet and a
 * custom cape (render layers that follow the player model), plus a particle trail behind you. Each has its own
 * color or rainbow; the halo and aura flare up when you get a rare drop.
 */
public final class Cosmetics extends RenderLayer<AvatarRenderState, PlayerModel> {
	public enum WingStyle { FEATHER, FAIRY }

	public enum TrailType { HEARTS, SPARKLES, DUST, FLAMES, NOTES, CHERRY, CLOUDS }

	public enum CapeStyle { SOLID, GRADIENT, RAINBOW, KITTY }

	private static long pulseStart = -100_000;
	private static float pulseStrength;
	private static Vec3 lastTrailPos;
	private static int trailTicks;

	private Cosmetics(RenderLayerParent<AvatarRenderState, PlayerModel> parent) {
		super(parent);
	}

	@SuppressWarnings("unchecked")
	public static void register() {
		LivingEntityRenderLayerRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
			if (renderer instanceof AvatarRenderer<?> avatar) {
				helper.register(new Cosmetics((RenderLayerParent<AvatarRenderState, PlayerModel>) (Object) avatar));
			}
		});
		// Our cape replaces your own one
		LivingEntityFeatureRenderEvents.ALLOW_CAPE_RENDER.register(state -> !(KittyConfig.get().cape && isYou(state)));
	}

	/** Makes the halo and aura flare up, more for rarer drops. */
	public static void pulse(DropTier tier) {
		pulseStart = Util.getMillis();
		pulseStrength = 0.4F + tier.ordinal() * 0.2F;
	}

	/** 0..1, fading over two seconds after a drop. */
	private static float pulse(long now) {
		float t = (now - pulseStart) / 2000F;
		return t >= 1F ? 0F : (1F - t) * (1F - t) * pulseStrength;
	}

	private static boolean isYou(AvatarRenderState state) {
		LocalPlayer player = Minecraft.getInstance().player;
		return player != null && state.id == player.getId();
	}

	/** A color setting's value now: fixed, or a rainbow cycling with the ClickGUI rainbow speed. */
	static int color(boolean rainbow, int rgb, long now, float offset) {
		if (!rainbow) {
			return rgb;
		}
		float period = Math.max(KittyConfig.get().rainbowSeconds, 0.5F) * 1000F;
		return Mth.hsvToRgb(((now % (long) period) / period + offset) % 1F, 0.7F, 1F);
	}

	@Override
	public void submit(PoseStack poseStack, SubmitNodeCollector collector, int light, AvatarRenderState state, float yRot, float xRot) {
		KittyConfig config = KittyConfig.get();
		if (state.isInvisible || !isYou(state)) {
			return;
		}
		long now = Util.getMillis();
		float pulse = pulse(now);
		if (config.aura) {
			renderAura(poseStack, collector, config, now, pulse);
		}
		if (config.cape) {
			renderCape(poseStack, collector, config, state, now);
		}
		if (config.wings) {
			renderWings(poseStack, collector, config, state, now);
		}
		if (config.catEars) {
			renderEars(poseStack, collector, config, now);
		}
		if (config.halo) {
			renderHalo(poseStack, collector, config, now, pulse);
		}
	}

	// ---- Halo ----

	private void renderHalo(PoseStack poseStack, SubmitNodeCollector collector, KittyConfig config, long now, float pulse) {
		poseStack.pushPose();
		getParentModel().head.translateAndRotate(poseStack);
		float above = config.chinaHat ? config.chinaHatHeight + 0.18F : 0.22F;
		float bob = Mth.sin(now / 600F) * 0.02F;
		poseStack.translate(0F, -0.5F - above + bob, 0F);
		Mc.rotate(poseStack, Axis.YP.rotationDegrees((now % 8000) / 8000F * 360F));
		float radius = config.haloSize;
		float width = 0.045F + pulse * 0.05F;
		int segments = 40;
		collector.submitCustomGeometry(poseStack, RenderTypes.debugQuads(), (pose, quads) -> {
			for (int i = 0; i < segments; i++) {
				float a0 = i / (float) segments * Mth.TWO_PI;
				float a1 = (i + 1) / (float) segments * Mth.TWO_PI;
				int c0 = color(config.haloRainbow, config.haloColor, now, i / (float) segments);
				int c1 = color(config.haloRainbow, config.haloColor, now, (i + 1) / (float) segments);
				int alpha = Mth.clamp((int) (220 + pulse * 35), 0, 255);
				ring(quads, pose, a0, a1, radius - width, radius + width, 0, c0, c1, alpha);
				// Soft glow around it
				int glow = Mth.clamp((int) (50 + pulse * 120), 0, 255);
				ring(quads, pose, a0, a1, radius + width, radius + width * 3F + pulse * 0.08F, 0, c0, c1, glow, 0);
				ring(quads, pose, a0, a1, radius - width * 3F - pulse * 0.08F, radius - width, 0, c0, c1, 0, glow);
			}
		});
		poseStack.popPose();
	}

	// ---- Cat ears ----

	private void renderEars(PoseStack poseStack, SubmitNodeCollector collector, KittyConfig config, long now) {
		poseStack.pushPose();
		getParentModel().head.translateAndRotate(poseStack);
		poseStack.translate(0F, -0.5F, 0F);
		int fur = config.catEarsMatchKitty ? coatColor(config.kittyCoat) : config.catEarsColor;
		int inner = 0xFF8FB8;
		// Every few seconds one ear flicks
		long cycle = now % 4200;
		float twitch = cycle < 180 ? Mth.sin(cycle / 180F * Mth.PI) * 22F : 0F;
		boolean leftTwitches = (now / 4200) % 2 == 0;
		for (int side : new int[] {-1, 1}) {
			poseStack.pushPose();
			poseStack.translate(side * 0.16F, 0F, 0F);
			float tilt = side * 12F + ((side < 0) == leftTwitches ? side * twitch : 0F);
			Mc.rotate(poseStack, Axis.ZP.rotationDegrees(tilt));
			collector.submitCustomGeometry(poseStack, RenderTypes.debugQuads(), (pose, quads) -> {
				float w = 0.1F;
				float h = 0.22F;
				float front = -0.07F;
				float back = 0.03F;
				int a = 0xFF000000;
				// Front and back faces, then the two slanted sides
				tri(quads, pose, -w, 0, front, w, 0, front, 0, -h, front, a | fur);
				tri(quads, pose, -w, 0, back, w, 0, back, 0, -h, back, a | darker(fur));
				quad(quads, pose, -w, 0, front, 0, -h, front, 0, -h, back, -w, 0, back, a | darker(fur));
				quad(quads, pose, w, 0, front, 0, -h, front, 0, -h, back, w, 0, back, a | darker(fur));
				// Pink inside
				tri(quads, pose, -w * 0.55F, -0.01F, front - 0.002F, w * 0.55F, -0.01F, front - 0.002F, 0, -h * 0.72F, front - 0.002F, a | inner);
			});
			poseStack.popPose();
		}
		poseStack.popPose();
	}

	private static int coatColor(KittySprite.Coat coat) {
		return switch (coat == null ? KittySprite.Coat.BLACK : coat) {
			case PINK -> 0xFF8FC4;
			case ORANGE, TABBY -> 0xF29A3A;
			case WHITE, CALICO -> 0xF4F2F0;
			case GRAY -> 0x8A8A96;
			case SIAMESE -> 0x5A4030;
			case RAINBOW -> Mth.hsvToRgb((Util.getMillis() % 4000) / 4000F, 0.45F, 1F);
			default -> 0x26232B;
		};
	}

	// ---- Wings ----

	/** Wing outline in the wing's own plane: x out from the back, y down. */
	private static final float[][] WING = {
			{0F, 0F}, {0.25F, -0.28F}, {0.62F, -0.42F}, {0.9F, -0.3F}, {0.86F, -0.05F}, {0.74F, 0.18F}, {0.55F, 0.38F},
			{0.32F, 0.5F}, {0.12F, 0.42F},
	};

	private void renderWings(PoseStack poseStack, SubmitNodeCollector collector, KittyConfig config, AvatarRenderState state, long now) {
		LocalPlayer player = Minecraft.getInstance().player;
		boolean airborne = player != null && (!player.onGround() || player.getAbilities().flying || state.isFallFlying);
		float speed = airborne ? 160F : 900F;
		float flap = Mth.sin(now / speed) * (airborne ? 32F : 9F);
		boolean fairy = config.wingStyle == WingStyle.FAIRY;
		int alpha = fairy ? 120 : 235;

		poseStack.pushPose();
		getParentModel().body.translateAndRotate(poseStack);
		poseStack.translate(0F, 0.16F, 0.14F);
		for (int side : new int[] {-1, 1}) {
			poseStack.pushPose();
			poseStack.translate(side * 0.06F, 0F, 0F);
			// Swept back from the shoulders, opening and closing with the flap
			Mc.rotate(poseStack, Axis.YP.rotationDegrees(side * -(28F + flap)));
			poseStack.scale(side * config.wingSize, config.wingSize, 1F);
			collector.submitCustomGeometry(poseStack, RenderTypes.debugQuads(), (pose, quads) -> {
				for (int i = 1; i < WING.length - 1; i++) {
					int c0 = color(config.wingsRainbow, config.wingsColor, now, i * 0.08F);
					int c1 = color(config.wingsRainbow, config.wingsColor, now, (i + 1) * 0.08F);
					quads.addVertex(pose, WING[0][0], WING[0][1], 0).setColor(alpha << 24 | lighter(c0));
					quads.addVertex(pose, WING[0][0], WING[0][1], 0).setColor(alpha << 24 | lighter(c0));
					quads.addVertex(pose, WING[i][0], WING[i][1], 0).setColor(alpha << 24 | c0);
					quads.addVertex(pose, WING[i + 1][0], WING[i + 1][1], 0).setColor(alpha << 24 | c1);
				}
			});
			// Feathers or veins
			collector.submitCustomGeometry(poseStack, RenderTypes.lines(), (pose, lines) -> {
				int vein = (fairy ? 0xC0000000 : 0xFF000000) | darker(color(config.wingsRainbow, config.wingsColor, now, 0.3F));
				for (int i = 2; i < WING.length - 1; i += fairy ? 2 : 1) {
					line(lines, pose, 0, 0, 0, WING[i][0] * 0.92F, WING[i][1] * 0.92F, 0, vein);
				}
				for (int i = 1; i < WING.length; i++) {
					line(lines, pose, WING[i - 1][0], WING[i - 1][1], 0, WING[i][0], WING[i][1], 0, vein);
				}
			});
			poseStack.popPose();
		}
		poseStack.popPose();
	}

	// ---- Aura ----

	private void renderAura(PoseStack poseStack, SubmitNodeCollector collector, KittyConfig config, long now, float pulse) {
		poseStack.pushPose();
		// Model space is upside down with the feet about 1.5 below the origin
		poseStack.translate(0F, 1.49F, 0F);
		Mc.rotate(poseStack, Axis.YP.rotationDegrees((now % 6000) / 6000F * 360F));
		float radius = config.auraSize * (1F + pulse * 0.5F);
		int segments = 48;
		collector.submitCustomGeometry(poseStack, RenderTypes.debugQuads(), (pose, quads) -> {
			for (int i = 0; i < segments; i++) {
				float a0 = i / (float) segments * Mth.TWO_PI;
				float a1 = (i + 1) / (float) segments * Mth.TWO_PI;
				int c0 = color(config.auraRainbow, config.auraColor, now, i / (float) segments);
				int c1 = color(config.auraRainbow, config.auraColor, now, (i + 1) / (float) segments);
				// Dashed outer ring that spins, over a soft fill
				if (i % 4 != 3) {
					ring(quads, pose, a0, a1, radius - 0.04F, radius, 0, c0, c1, Mth.clamp((int) (200 + pulse * 55), 0, 255));
				}
				ring(quads, pose, a0, a1, 0F, radius - 0.06F, 0, c0, c1, 0, Mth.clamp((int) (60 + pulse * 120), 0, 255));
			}
		});
		poseStack.popPose();
	}

	// ---- Cape ----

	private static final String[] PAW = {".X.X.", "X...X", ".XXX.", ".XXX."};

	private void renderCape(PoseStack poseStack, SubmitNodeCollector collector, KittyConfig config, AvatarRenderState state, long now) {
		poseStack.pushPose();
		getParentModel().body.translateAndRotate(poseStack);
		poseStack.translate(0F, 0F, 0.135F);
		// Same sway as the vanilla cape
		Mc.rotate(poseStack, Axis.XP.rotationDegrees(6F + state.capeLean / 2F + state.capeFlap));
		Mc.rotate(poseStack, Axis.ZP.rotationDegrees(state.capeLean2 / 2F));
		collector.submitCustomGeometry(poseStack, RenderTypes.debugQuads(), (pose, quads) -> {
			int columns = 10;
			int rows = 16;
			float cell = 1F / 16F;
			for (int r = 0; r < rows; r++) {
				for (int c = 0; c < columns; c++) {
					int rgb = capeColor(config, r, c, rows, now);
					float x0 = -0.3125F + c * cell;
					float y0 = r * cell;
					quads.addVertex(pose, x0, y0, 0).setColor(0xFF000000 | rgb);
					quads.addVertex(pose, x0 + cell, y0, 0).setColor(0xFF000000 | rgb);
					quads.addVertex(pose, x0 + cell, y0 + cell, 0).setColor(0xFF000000 | rgb);
					quads.addVertex(pose, x0, y0 + cell, 0).setColor(0xFF000000 | rgb);
				}
			}
		});
		poseStack.popPose();
	}

	private static int capeColor(KittyConfig config, int r, int c, int rows, long now) {
		return switch (config.capeStyle == null ? CapeStyle.SOLID : config.capeStyle) {
			case SOLID -> config.capeColor;
			case GRADIENT -> lerp(config.capeColor, config.capeColor2, r / (float) (rows - 1));
			case RAINBOW -> color(true, 0, now, r / (float) rows * 0.6F);
			case KITTY -> {
				// Pink with black paw prints, staggered
				int pr = r % 8;
				int pc = (c + (r / 8) * 5) % 10;
				boolean paw = pr < PAW.length && pc < 5 && PAW[pr].charAt(pc) == 'X';
				yield paw ? 0x26232B : (r + c) % 2 == 0 ? 0xFF8FC4 : 0xFF9ACB;
			}
		};
	}

	// ---- Trail ----

	/** Called every client tick: drops particles behind you while you move. */
	public static void tick() {
		KittyConfig config = KittyConfig.get();
		Minecraft client = Minecraft.getInstance();
		LocalPlayer player = client.player;
		if (!config.trail || player == null || client.level == null || player.isInvisible()) {
			lastTrailPos = null;
			return;
		}
		Vec3 pos = player.position();
		boolean moving = lastTrailPos != null && pos.distanceToSqr(lastTrailPos) > 0.0004;
		lastTrailPos = pos;
		if (!moving || config.trailSprintOnly && !player.isSprinting() || ++trailTicks % 2 != 0) {
			return;
		}
		ThreadLocalRandom random = ThreadLocalRandom.current();
		Vec3 behind = pos.subtract(player.getLookAngle().multiply(0.4, 0, 0.4));
		for (int i = 0; i < 2; i++) {
			double x = behind.x + random.nextGaussian() * 0.15;
			double y = behind.y + 0.1 + random.nextDouble() * 0.5;
			double z = behind.z + random.nextGaussian() * 0.15;
			ParticleOptions particle = switch (config.trailType == null ? TrailType.HEARTS : config.trailType) {
				case HEARTS -> ParticleTypes.HEART;
				case SPARKLES -> ParticleTypes.END_ROD;
				case FLAMES -> ParticleTypes.FLAME;
				case NOTES -> ParticleTypes.NOTE;
				case CHERRY -> ParticleTypes.CHERRY_LEAVES;
				case CLOUDS -> ParticleTypes.CLOUD;
				case DUST -> new DustParticleOptions(color(config.trailRainbow, config.trailColor, Util.getMillis(), random.nextFloat() * 0.15F), 1.2F);
			};
			// Notes take their color from the x speed
			double vx = config.trailType == TrailType.NOTES ? random.nextDouble() : 0;
			client.level.addParticle(particle, x, y, z, vx, config.trailType == TrailType.SPARKLES ? 0.02 : 0, 0);
		}
	}

	// ---- Geometry ----

	private static void ring(VertexConsumer quads, PoseStack.Pose pose, float a0, float a1, float inner, float outer, float y,
			int c0, int c1, int alpha) {
		ring(quads, pose, a0, a1, inner, outer, y, c0, c1, alpha, alpha);
	}

	/** One segment of a flat ring, with separate alpha at the inner and outer edges for soft glows. */
	private static void ring(VertexConsumer quads, PoseStack.Pose pose, float a0, float a1, float inner, float outer, float y,
			int c0, int c1, int innerAlpha, int outerAlpha) {
		float cos0 = Mth.cos(a0);
		float sin0 = Mth.sin(a0);
		float cos1 = Mth.cos(a1);
		float sin1 = Mth.sin(a1);
		quads.addVertex(pose, cos0 * inner, y, sin0 * inner).setColor(innerAlpha << 24 | c0 & 0xFFFFFF);
		quads.addVertex(pose, cos1 * inner, y, sin1 * inner).setColor(innerAlpha << 24 | c1 & 0xFFFFFF);
		quads.addVertex(pose, cos1 * outer, y, sin1 * outer).setColor(outerAlpha << 24 | c1 & 0xFFFFFF);
		quads.addVertex(pose, cos0 * outer, y, sin0 * outer).setColor(outerAlpha << 24 | c0 & 0xFFFFFF);
	}

	private static void tri(VertexConsumer quads, PoseStack.Pose pose, float x1, float y1, float z1, float x2, float y2, float z2,
			float x3, float y3, float z3, int argb) {
		quads.addVertex(pose, x1, y1, z1).setColor(argb);
		quads.addVertex(pose, x2, y2, z2).setColor(argb);
		quads.addVertex(pose, x3, y3, z3).setColor(argb);
		quads.addVertex(pose, x3, y3, z3).setColor(argb);
	}

	private static void quad(VertexConsumer quads, PoseStack.Pose pose, float x1, float y1, float z1, float x2, float y2, float z2,
			float x3, float y3, float z3, float x4, float y4, float z4, int argb) {
		quads.addVertex(pose, x1, y1, z1).setColor(argb);
		quads.addVertex(pose, x2, y2, z2).setColor(argb);
		quads.addVertex(pose, x3, y3, z3).setColor(argb);
		quads.addVertex(pose, x4, y4, z4).setColor(argb);
	}

	private static void line(VertexConsumer lines, PoseStack.Pose pose, float x1, float y1, float z1, float x2, float y2, float z2, int argb) {
		float dx = x2 - x1;
		float dy = y2 - y1;
		float dz = z2 - z1;
		float length = Mth.sqrt(dx * dx + dy * dy + dz * dz);
		if (length < 1.0E-5F) {
			return;
		}
		lines.addVertex(pose, x1, y1, z1).setColor(argb).setNormal(pose, dx / length, dy / length, dz / length).setLineWidth(1.5F);
		lines.addVertex(pose, x2, y2, z2).setColor(argb).setNormal(pose, dx / length, dy / length, dz / length).setLineWidth(1.5F);
	}

	private static int darker(int rgb) {
		return lerp(rgb, 0x000000, 0.3F);
	}

	private static int lighter(int rgb) {
		return lerp(rgb, 0xFFFFFF, 0.35F);
	}

	private static int lerp(int from, int to, float t) {
		int r = (int) Mth.lerp(t, from >> 16 & 0xFF, to >> 16 & 0xFF);
		int g = (int) Mth.lerp(t, from >> 8 & 0xFF, to >> 8 & 0xFF);
		int b = (int) Mth.lerp(t, from & 0xFF, to & 0xFF);
		return r << 16 | g << 8 | b;
	}
}
