package com.exkor.kittyaddon.animation;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.skyblock.Prices;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import org.joml.Matrix3x2fStack;

/** A single drop animation: sunburst, particle burst, bouncing title and the item name. */
final class DropAnimation {
	private static final long TITLE_IN_MS = 500;
	private static final long ITEM_DELAY_MS = 250;
	private static final long ITEM_IN_MS = 350;
	private static final long FADE_OUT_MS = 500;

	private final DropTier tier;
	private final String itemName;
	private final int itemColor;
	private final String subtitle;
	private final String priceId;
	private final long startMs = Util.getMillis();
	private final List<Particle> particles = new ArrayList<>();
	private long lastFrameMs = startMs;
	private boolean spawned;

	DropAnimation(DropTier tier, String itemName, int itemColor, String subtitle, String priceId) {
		this.tier = tier;
		this.itemName = itemName;
		this.itemColor = itemColor;
		this.subtitle = subtitle;
		this.priceId = priceId;
	}

	/** Animations wait in a queue, so the clock starts when one actually begins playing. */
	DropAnimation restarted() {
		return new DropAnimation(tier, itemName, itemColor, subtitle, priceId);
	}

	DropTier tier() {
		return tier;
	}

	String itemName() {
		return itemName;
	}

	boolean isFinished() {
		return Util.getMillis() - startMs > tier.durationMs;
	}

	void render(GuiGraphicsExtractor graphics) {
		long now = Util.getMillis();
		long t = now - startMs;
		float dt = Math.min((now - lastFrameMs) / 1000F, 0.1F);
		lastFrameMs = now;

		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		float cx = width / 2F;
		float cy = height / 3F;
		float fade = t > tier.durationMs - FADE_OUT_MS ? (tier.durationMs - t) / (float) FADE_OUT_MS : 1F;
		fade = Mth.clamp(fade, 0F, 1F);
		int titleColor = tier == DropTier.RNGESUS ? rainbow(t) : tier.color;

		if (!spawned) {
			spawnParticles(cx, cy);
			spawned = true;
		}

		if (tier.flash && t < 350) {
			graphics.fill(0, 0, width, height, argb(0.35F * (1F - t / 350F), titleColor));
		}

		if (tier.rays) {
			renderRays(graphics, cx, cy, t, fade, titleColor);
		}

		renderParticles(graphics, dt, fade);

		Font font = Minecraft.getInstance().font;
		Matrix3x2fStack pose = graphics.pose();

		float titleScale = 2.2F * elasticOut(Math.min(t / (float) TITLE_IN_MS, 1F));
		if (titleScale > 0.01F) {
			pose.pushMatrix();
			pose.translate(cx, cy);
			pose.scale(titleScale, titleScale);
			graphics.centeredText(font, tier.title, 0, -font.lineHeight / 2, argb(fade, titleColor));
			pose.popMatrix();
		}

		long itemT = t - ITEM_DELAY_MS;
		if (itemT > 0) {
			float progress = easeOutCubic(Math.min(itemT / (float) ITEM_IN_MS, 1F));
			// Higher tiers keep pulsing gently once the name has landed
			float pulse = tier.ordinal() >= DropTier.CRAZY_RARE.ordinal() ? 1F + 0.05F * Mth.sin(itemT / 150F) : 1F;
			float itemScale = 1.4F * pulse;

			pose.pushMatrix();
			pose.translate(cx, cy + 22 + (1F - progress) * 12F);
			pose.scale(itemScale, itemScale);
			graphics.centeredText(font, itemName, 0, -font.lineHeight / 2, argb(progress * fade, itemColor));
			pose.popMatrix();

			int lineY = (int) (cy + 36 + (1F - progress) * 12F);
			if (subtitle != null && KittyConfig.get().showOdds) {
				graphics.centeredText(font, subtitle, (int) cx, lineY, argb(progress * fade * 0.8F, 0xAAAAAA));
				lineY += 11;
			}
			Double price = KittyConfig.get().showPrice ? Prices.get(priceId) : null;
			if (price != null) {
				graphics.centeredText(font, "Worth ~" + Prices.formatCoins(price) + " coins", (int) cx, lineY, argb(progress * fade, 0xFFAA00));
			}
		}
	}

	private void renderRays(GuiGraphicsExtractor graphics, float cx, float cy, long t, float fade, int color) {
		int rays = 12;
		float grow = easeOutCubic(Math.min(t / 600F, 1F));
		float length = 90F * grow;
		float alpha = 0.18F * fade;
		Matrix3x2fStack pose = graphics.pose();

		pose.pushMatrix();
		pose.translate(cx, cy);
		pose.rotate(t / 2500F);
		for (int i = 0; i < rays; i++) {
			pose.pushMatrix();
			pose.rotate(Mth.TWO_PI * i / rays);
			graphics.fill(0, -3, (int) length, 3, argb(alpha, color));
			graphics.fill(0, -1, (int) (length * 1.15F), 1, argb(alpha * 1.5F, color));
			pose.popMatrix();
		}
		pose.popMatrix();
	}

	private void spawnParticles(float cx, float cy) {
		ThreadLocalRandom random = ThreadLocalRandom.current();
		for (int i = 0; i < tier.particles; i++) {
			float angle = random.nextFloat() * Mth.TWO_PI;
			float speed = 60F + random.nextFloat() * 140F;
			int color = random.nextFloat() < 0.6F ? itemColor : (tier == DropTier.RNGESUS ? rainbow(random.nextInt(3000)) : tier.color);
			particles.add(new Particle(
					cx, cy,
					Mth.cos(angle) * speed, Mth.sin(angle) * speed - 40F,
					1F + random.nextFloat() * 2.5F,
					1.0F + random.nextFloat() * 0.9F,
					color));
		}
	}

	private void renderParticles(GuiGraphicsExtractor graphics, float dt, float fade) {
		for (Particle p : particles) {
			p.age += dt;
			if (p.age >= p.life) {
				continue;
			}
			p.vy += 120F * dt;
			p.vx *= 1F - 0.8F * dt;
			p.x += p.vx * dt;
			p.y += p.vy * dt;

			float alpha = (1F - p.age / p.life) * fade;
			int half = Math.max(1, Math.round(p.size / 2F));
			int x = Math.round(p.x);
			int y = Math.round(p.y);
			graphics.fill(x - half, y - half, x + half, y + half, argb(alpha, p.color));
		}
	}

	private static int argb(float alpha, int rgb) {
		int a = Mth.clamp((int) (alpha * 255F), 0, 255);
		return a << 24 | rgb & 0xFFFFFF;
	}

	private static int rainbow(long t) {
		return Mth.hsvToRgb((t % 1500) / 1500F, 0.75F, 1F);
	}

	private static float easeOutCubic(float x) {
		float inv = 1F - x;
		return 1F - inv * inv * inv;
	}

	private static float elasticOut(float x) {
		if (x <= 0F || x >= 1F) {
			return x;
		}
		return (float) (Math.pow(2, -10 * x) * Math.sin((x * 10 - 0.75) * (2 * Math.PI / 3)) + 1);
	}

	private static final class Particle {
		float x;
		float y;
		float vx;
		float vy;
		final float size;
		final float life;
		final int color;
		float age;

		Particle(float x, float y, float vx, float vy, float size, float life, int color) {
			this.x = x;
			this.y = y;
			this.vx = vx;
			this.vy = vy;
			this.size = size;
			this.life = life;
			this.color = color;
		}
	}
}
