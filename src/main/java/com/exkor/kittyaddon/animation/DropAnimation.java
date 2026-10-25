package com.exkor.kittyaddon.animation;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.skyblock.DropChances;
import com.exkor.kittyaddon.skyblock.Prices;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;

/**
 * A single drop animation: the title drops in letter by letter, the item's icon zooms in big with shockwave
 * rings, rays and a particle burst behind it, confetti rains down, and higher tiers shake the camera.
 */
final class DropAnimation {
	private static final long LETTER_STAGGER_MS = 35;
	private static final long LETTER_IN_MS = 420;
	private static final long ICON_DELAY_MS = 120;
	private static final long ICON_IN_MS = 650;
	private static final long RING_STAGGER_MS = 170;
	private static final long RING_MS = 750;
	private static final long NAME_DELAY_MS = 450;
	private static final long NAME_IN_MS = 350;
	private static final long FADE_OUT_MS = 600;
	private static final float ICON_SCALE = 4.5F;
	private static final int[] CONFETTI_COLORS = {0xFF5555, 0xFFAA00, 0xFFFF55, 0x55FF55, 0x55FFFF, 0x5599FF, 0xFF55FF, 0xFFFFFF};

	private final DropTier tier;
	private final String itemName;
	private final int itemColor;
	private final String subtitle;
	private final String priceId;
	private final ItemStack icon;
	private final long startMs = Util.getMillis();
	private final List<Particle> burst = new ArrayList<>();
	private final List<Confetti> confetti = new ArrayList<>();
	private long lastFrameMs = startMs;
	private boolean started;

	DropAnimation(DropTier tier, String itemName, int itemColor, String subtitle, String priceId) {
		this.tier = tier;
		this.itemName = itemName;
		this.itemColor = itemColor;
		this.subtitle = subtitle;
		this.priceId = priceId;
		this.icon = DropChances.createStack(itemName);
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
		float titleY = height * 0.22F;
		float iconY = height * 0.40F;
		float fade = Mth.clamp((tier.durationMs - t) / (float) FADE_OUT_MS, 0F, 1F);
		int accent = tier == DropTier.RNGESUS ? rainbow(t, 0) : tier.color;

		if (!started) {
			started = true;
			spawnBurst(cx, iconY);
			spawnConfetti(width, height);
			if (tier.shake > 0 && KittyConfig.get().screenShake) {
				ScreenShake.trigger(tier.shake, 900);
			}
		}

		if (tier.flash && t < 350) {
			graphics.fill(0, 0, width, height, argb(0.35F * (1F - t / 350F), accent));
		}

		renderConfetti(graphics, dt, height, fade);
		if (tier.rays) {
			renderRays(graphics, cx, iconY, t, fade, accent);
		}
		renderRings(graphics, cx, iconY, t, fade, accent);
		renderBurst(graphics, dt, fade);
		renderIcon(graphics, cx, iconY, t, fade, accent);

		Font font = Minecraft.getInstance().font;
		renderTitle(graphics, font, cx, titleY, t, fade);
		renderName(graphics, font, cx, iconY + 44, t, fade);
	}

	/** Each letter drops in with a bounce, staggered left to right; RNGesus letters each get their own hue. */
	private void renderTitle(GuiGraphicsExtractor graphics, Font font, float cx, float y, long t, float fade) {
		float scale = 2.4F;
		String title = tier.title;
		float left = cx - font.width(title) * scale / 2F;
		Matrix3x2fStack pose = graphics.pose();
		for (int i = 0; i < title.length(); i++) {
			long letterT = t - i * LETTER_STAGGER_MS;
			if (letterT <= 0) {
				break;
			}
			float p = Math.min(letterT / (float) LETTER_IN_MS, 1F);
			float drop = (1F - elasticOut(p)) * -26F;
			int color = tier == DropTier.RNGESUS ? rainbow(t, i * 3) : tier.color;
			String letter = String.valueOf(title.charAt(i));

			pose.pushMatrix();
			pose.translate(left + font.width(title.substring(0, i)) * scale, y + drop);
			pose.scale(scale, scale);
			graphics.text(font, letter, 0, 0, argb(Math.min(p * 3F, 1F) * fade, color), true);
			pose.popMatrix();
		}
	}

	/** The item zooms in from nothing with an elastic overshoot, then floats with a gentle wobble. */
	private void renderIcon(GuiGraphicsExtractor graphics, float cx, float cy, long t, float fade, int accent) {
		long iconT = t - ICON_DELAY_MS;
		if (iconT <= 0) {
			return;
		}
		float p = Math.min(iconT / (float) ICON_IN_MS, 1F);
		float scale = ICON_SCALE * elasticOut(p) * (0.75F + 0.25F * fade);
		Matrix3x2fStack pose = graphics.pose();

		// Soft glow: a few rotating diamonds in the tier color
		pose.pushMatrix();
		pose.translate(cx, cy);
		for (int i = 0; i < 3; i++) {
			float size = scale * (5.5F + i * 2.2F);
			pose.pushMatrix();
			pose.rotate(t / (900F + i * 400F) * (i % 2 == 0 ? 1 : -1) + Mth.PI / 4);
			graphics.fill((int) -size, (int) -size, (int) size, (int) size, argb(0.10F * fade, accent));
			pose.popMatrix();
		}
		pose.popMatrix();

		float wobble = Mth.sin(iconT / 260F) * 0.12F * p;
		float bob = Mth.sin(iconT / 400F) * 2F * p;
		pose.pushMatrix();
		pose.translate(cx, cy + bob);
		pose.rotate(wobble);
		pose.scale(scale, scale);
		graphics.item(icon, -8, -8);
		pose.popMatrix();
	}

	/** Shockwave rings: thin circles that expand from the icon and fade. */
	private void renderRings(GuiGraphicsExtractor graphics, float cx, float cy, long t, float fade, int accent) {
		Matrix3x2fStack pose = graphics.pose();
		int segments = 56;
		for (int ring = 0; ring < tier.rings; ring++) {
			long ringT = t - ICON_DELAY_MS - ring * RING_STAGGER_MS;
			if (ringT <= 0 || ringT >= RING_MS) {
				continue;
			}
			float p = ringT / (float) RING_MS;
			float radius = 12F + (110F + ring * 25F) * easeOutCubic(p);
			float thickness = 3.5F * (1F - p) + 1F;
			float alpha = 0.85F * (1F - p) * fade;
			float segmentLength = Mth.TWO_PI * radius / segments + 1F;

			pose.pushMatrix();
			pose.translate(cx, cy);
			for (int i = 0; i < segments; i++) {
				pose.pushMatrix();
				pose.rotate(Mth.TWO_PI * i / segments);
				pose.translate(radius, 0);
				graphics.fill(0, (int) (-segmentLength / 2), Math.max(1, (int) thickness), (int) Math.ceil(segmentLength / 2),
						argb(alpha, accent));
				pose.popMatrix();
			}
			pose.popMatrix();
		}
	}

	private void renderName(GuiGraphicsExtractor graphics, Font font, float cx, float y, long t, float fade) {
		long nameT = t - NAME_DELAY_MS;
		if (nameT <= 0) {
			return;
		}
		float p = easeOutCubic(Math.min(nameT / (float) NAME_IN_MS, 1F));
		float pulse = tier.ordinal() >= DropTier.CRAZY_RARE.ordinal() ? 1F + 0.05F * Mth.sin(nameT / 150F) : 1F;
		float scale = 1.6F * pulse;
		float slide = (1F - p) * 10F;
		Matrix3x2fStack pose = graphics.pose();

		pose.pushMatrix();
		pose.translate(cx, y + slide);
		pose.scale(scale, scale);
		graphics.centeredText(font, itemName, 0, -font.lineHeight / 2, argb(p * fade, itemColor));
		pose.popMatrix();

		int lineY = (int) (y + 14 + slide);
		if (subtitle != null && KittyConfig.get().showOdds) {
			graphics.centeredText(font, subtitle, (int) cx, lineY, argb(p * fade * 0.85F, 0xBBBBBB));
			lineY += 11;
		}
		Double price = KittyConfig.get().showPrice ? Prices.get(priceId) : null;
		if (price != null) {
			graphics.centeredText(font, "Worth ~" + Prices.formatCoins(price) + " coins", (int) cx, lineY, argb(p * fade, 0xFFAA00));
		}
	}

	private void renderRays(GuiGraphicsExtractor graphics, float cx, float cy, long t, float fade, int color) {
		int rays = 14;
		float grow = easeOutCubic(Math.min(t / 600F, 1F));
		float length = 120F * grow;
		float alpha = 0.16F * fade;
		Matrix3x2fStack pose = graphics.pose();

		pose.pushMatrix();
		pose.translate(cx, cy);
		pose.rotate(t / 2500F);
		for (int i = 0; i < rays; i++) {
			pose.pushMatrix();
			pose.rotate(Mth.TWO_PI * i / rays);
			graphics.fill(0, -4, (int) length, 4, argb(alpha, color));
			graphics.fill(0, -1, (int) (length * 1.15F), 1, argb(alpha * 1.5F, color));
			pose.popMatrix();
		}
		pose.popMatrix();
	}

	private void spawnBurst(float cx, float cy) {
		ThreadLocalRandom random = ThreadLocalRandom.current();
		for (int i = 0; i < tier.particles; i++) {
			float angle = random.nextFloat() * Mth.TWO_PI;
			float speed = 70F + random.nextFloat() * 170F;
			int color = random.nextFloat() < 0.6F ? itemColor : (tier == DropTier.RNGESUS ? rainbow(random.nextInt(3000), 0) : tier.color);
			burst.add(new Particle(cx, cy, Mth.cos(angle) * speed, Mth.sin(angle) * speed - 50F,
					1F + random.nextFloat() * 2.5F, 1.0F + random.nextFloat() * 0.9F, color));
		}
	}

	private void renderBurst(GuiGraphicsExtractor graphics, float dt, float fade) {
		for (Particle p : burst) {
			p.age += dt;
			if (p.age >= p.life) {
				continue;
			}
			p.vy += 140F * dt;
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

	/** Confetti starts above the screen in a staggered band so it keeps falling for a while. */
	private void spawnConfetti(int width, int height) {
		ThreadLocalRandom random = ThreadLocalRandom.current();
		for (int i = 0; i < tier.confetti; i++) {
			confetti.add(new Confetti(
					random.nextFloat() * width,
					-10F - random.nextFloat() * height * 0.7F,
					35F + random.nextFloat() * 55F,
					random.nextFloat() * Mth.TWO_PI,
					(random.nextFloat() - 0.5F) * 9F,
					1.5F + random.nextFloat() * 2F,
					CONFETTI_COLORS[random.nextInt(CONFETTI_COLORS.length)]));
		}
	}

	private void renderConfetti(GuiGraphicsExtractor graphics, float dt, int height, float fade) {
		Matrix3x2fStack pose = graphics.pose();
		for (Confetti c : confetti) {
			c.y += c.fallSpeed * dt;
			c.phase += dt * 3F;
			c.rotation += c.spin * dt;
			if (c.y < -4 || c.y > height + 4) {
				continue;
			}
			float x = c.x + Mth.sin(c.phase) * 14F;
			// Flip: the piece narrows as it tumbles, which sells the 3D spin
			float flip = Math.abs(Mth.cos(c.phase * 1.7F));
			pose.pushMatrix();
			pose.translate(x, c.y);
			pose.rotate(c.rotation);
			pose.scale(Math.max(flip, 0.15F), 1F);
			graphics.fill((int) -c.size, (int) (-c.size * 1.8F), (int) c.size, (int) (c.size * 1.8F), argb(0.9F * fade, c.color));
			pose.popMatrix();
		}
	}

	private static int argb(float alpha, int rgb) {
		int a = Mth.clamp((int) (alpha * 255F), 0, 255);
		return a << 24 | rgb & 0xFFFFFF;
	}

	private static int rainbow(long t, int offset) {
		return Mth.hsvToRgb(((t % 1500) / 1500F + offset * 0.02F) % 1F, 0.7F, 1F);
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

	private static final class Confetti {
		final float x;
		float y;
		final float fallSpeed;
		float phase;
		final float spin;
		float rotation;
		final float size;
		final int color;

		Confetti(float x, float y, float fallSpeed, float phase, float spin, float size, int color) {
			this.x = x;
			this.y = y;
			this.fallSpeed = fallSpeed;
			this.phase = phase;
			this.spin = spin;
			this.size = size;
			this.color = color;
		}
	}
}
