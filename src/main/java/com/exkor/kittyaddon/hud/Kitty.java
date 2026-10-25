package com.exkor.kittyaddon.hud;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import com.exkor.kittyaddon.animation.DropTier;
import com.exkor.kittyaddon.config.KittyConfig;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2fStack;

/**
 * A little pixel-art cat in the corner of the HUD that reacts to what happens: it blinks and swishes its tail,
 * falls asleep when you're AFK, hops with hearts on rare drops, goes wild with sparkles on crazy rare and RNGesus
 * drops (and gold case openings), and purrs when you pet it (click it with chat open).
 */
public final class Kitty {
	/** 16x15 front-facing sitting cat. B body, D side shade, C chest tuft, P inner ear / nose, E eye, W eye shine, F paws. */
	private static final String[] SPRITE = {
			"...B......B.....",
			"..BPB....BPB....",
			"..BPPBBBBPPB....",
			"..BBBBBBBBBB....",
			".BBEEBBBBEEBB...",
			".BBEWBBBBEWBB...",
			".BBBBBPPBBBBB...",
			"..BBBBBBBBBB....",
			"...BBBBBBBB.....",
			"..BBBBCCBBBB....",
			".DBBBBCCBBBBD...",
			".DBBBBBBBBBBD...",
			".DBBBBBBBBBBD...",
			".DBBBBBBBBBBD...",
			".BBFFBBBBFFBB...",
	};
	private static final int W = 16;
	private static final int H = SPRITE.length;
	/** Tail pixels {row, col}: resting curled by the body, and flicked up. */
	private static final int[][] TAIL_DOWN = {{13, 13}, {13, 14}, {12, 15}, {11, 15}, {10, 15}, {9, 14}};
	private static final int[][] TAIL_UP = {{13, 13}, {12, 14}, {11, 14}, {10, 15}, {9, 15}, {8, 14}};
	private static final int[][] LEFT_EYE = {{4, 3}, {4, 4}, {5, 3}, {5, 4}};
	private static final int[][] RIGHT_EYE = {{4, 9}, {4, 10}, {5, 9}, {5, 10}};
	/** Pixel heart, 5x4. */
	private static final String[] HEART = {".X.X.", "XXXXX", ".XXX.", "..X.."};

	/** Fur colors: body, side shade, chest tuft, paws, outline, eye. */
	public enum Coat {
		BLACK("Black", 0x26232B, 0x1A171E, 0x3A3540, 0x3A3540, 0x6A5470, 0xC8F25A),
		PINK("Pink", 0xFF8FC4, 0xE86AA6, 0xFFD0E6, 0xFFD0E6, 0x5A1F3C, 0x3BA3FF),
		ORANGE("Orange", 0xF29A3A, 0xD47A22, 0xFFE2C0, 0xFFE2C0, 0x4A2A10, 0x6CD45A),
		WHITE("White", 0xF4F2F0, 0xD8D4D0, 0xFFFFFF, 0xFFFFFF, 0x4A4A55, 0x4AA8FF),
		GRAY("Gray", 0x8A8A96, 0x6E6E7A, 0xC4C4CC, 0xC4C4CC, 0x2A2A33, 0xFFD23A);

		public final String label;
		final int body;
		final int shade;
		final int tuft;
		final int paws;
		final int outline;
		final int eye;

		Coat(String label, int body, int shade, int tuft, int paws, int outline, int eye) {
			this.label = label;
			this.body = body;
			this.shade = shade;
			this.tuft = tuft;
			this.paws = paws;
			this.outline = outline;
			this.eye = eye;
		}
	}

	public enum Corner { BOTTOM_RIGHT, BOTTOM_LEFT }

	private enum Mood { IDLE, SLEEP, HAPPY, ECSTATIC, PET }

	private enum Eyes { OPEN, CLOSED, HAPPY, STARS }

	private static final long AFK_MS = 60_000;
	private static final int INNER_EAR = 0xFF8FB8;
	private static final int NOSE = 0xFF6FA0;
	private static final int MOUTH = 0xA0284A;

	private static Mood mood = Mood.IDLE;
	private static long moodUntil;
	private static long moodStart;
	private static long nextBlink = Util.getMillis() + 3000;
	private static long nextMeow = Util.getMillis() + 120_000;
	private static long lastActive = Util.getMillis();
	private static Vec3 lastPos;
	private static float lastYaw;
	private static String bubble;
	private static long bubbleUntil;
	private static final List<Particle> particles = new ArrayList<>();
	private static long lastFrame = Util.getMillis();
	/** Where the cat was last drawn, for petting. */
	private static int drawnX;
	private static int drawnY;
	private static int drawnSize;

	private Kitty() {
	}

	public static void register() {
		// Pet the cat: click it while chat is open (the HUD stays visible behind chat)
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (screen instanceof ChatScreen) {
				ScreenMouseEvents.allowMouseClick(screen).register((s, click) -> {
					if (KittyConfig.get().kitty && click.x() >= drawnX && click.x() < drawnX + drawnSize
							&& click.y() >= drawnY && click.y() < drawnY + drawnSize) {
						pet();
						return false;
					}
					return true;
				});
			}
		});
	}

	/** Reacts to a drop (or a case opening landing): hearts for rare drops, a full freak-out for crazy rare and up. */
	public static void react(DropTier tier) {
		if (!KittyConfig.get().kitty) {
			return;
		}
		boolean wild = tier.ordinal() >= DropTier.CRAZY_RARE.ordinal();
		setMood(wild ? Mood.ECSTATIC : Mood.HAPPY, wild ? 5000 : 3000);
		lastActive = Util.getMillis();
		say(switch (tier) {
			case RARE -> "mrrp!";
			case VERY_RARE -> "meow!!";
			case CRAZY_RARE -> "MEOW!!!";
			case RNGESUS -> "MEOWWW!!!";
		}, wild ? 3000 : 2000);
		if (KittyConfig.get().sounds) {
			Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.CAT_AMBIENT_BABY.value(), wild ? 1.4F : 1.2F, 0.6F));
		}
	}

	public static void pet() {
		setMood(Mood.PET, 2200);
		lastActive = Util.getMillis();
		say("purr~", 1800);
		for (int i = 0; i < 4; i++) {
			spawnHeart(0);
		}
		if (KittyConfig.get().sounds) {
			Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.CAT_PURR_BABY.value(), 1.0F, 0.9F));
		}
	}

	/** For /kittyaddon kitty: previews a mood. */
	public static boolean preview(String what) {
		switch (what) {
			case "happy" -> react(DropTier.VERY_RARE);
			case "wild" -> react(DropTier.RNGESUS);
			case "pet" -> pet();
			case "sleep" -> {
				lastActive = Util.getMillis() - AFK_MS;
				mood = Mood.IDLE;
			}
			default -> {
				return false;
			}
		}
		return true;
	}

	private static void setMood(Mood next, long ms) {
		mood = next;
		moodStart = Util.getMillis();
		moodUntil = moodStart + ms;
	}

	private static void say(String text, long ms) {
		bubble = text;
		bubbleUntil = Util.getMillis() + ms;
	}

	public static void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		KittyConfig config = KittyConfig.get();
		if (!config.kitty || client.options.hideGui || client.player == null) {
			return;
		}
		long now = Util.getMillis();
		float dt = Math.min((now - lastFrame) / 1000F, 0.1F);
		lastFrame = now;
		updateMood(client, now);

		int scale = Mth.clamp(config.kittyScale, 1, 6);
		int size = W * scale;
		int x = config.kittyCorner == Corner.BOTTOM_LEFT ? 6 : graphics.guiWidth() - size - 6;
		int y = graphics.guiHeight() - H * scale - 6;
		drawnX = x;
		drawnY = y;
		drawnSize = size;

		long t = now - moodStart;
		float hop = 0;
		float spin = 0;
		float squash = 1;
		switch (mood) {
			case HAPPY -> hop = Math.abs(Mth.sin(t / 160F)) * 5 * scale / 2F;
			case ECSTATIC -> {
				hop = Math.abs(Mth.sin(t / 130F)) * 9 * scale / 2F;
				// One full flip early on
				if (t > 300 && t < 900) {
					spin = (t - 300) / 600F * 360F;
				}
				if (ThreadLocalRandom.current().nextFloat() < 0.18F) {
					spawnSparkle();
				}
			}
			case PET -> squash = 1F - 0.06F * Math.abs(Mth.sin(t / 120F));
			case SLEEP -> squash = 1F + 0.03F * Mth.sin(now / 700F);
			case IDLE -> {
			}
		}
		if (mood == Mood.HAPPY && ThreadLocalRandom.current().nextFloat() < 0.08F) {
			spawnHeart(0);
		}
		if (mood == Mood.SLEEP && ThreadLocalRandom.current().nextFloat() < 0.012F) {
			particles.add(new Particle(Particle.Kind.ZZZ, size * 0.6F, size * 0.1F, 6, -10, 2.2F));
		}

		// Soft shadow, smaller while airborne
		float shadow = 1F - Math.min(hop / (10F * scale), 0.6F);
		int shadowW = (int) (size * 0.7F * shadow);
		graphics.fill(x + size / 2 - shadowW / 2 - scale, y + H * scale - scale / 2, x + size / 2 + shadowW / 2 - scale,
				y + H * scale + scale / 2 + 1, 0x50000000);

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x + size / 2F, y + H * scale - hop);
		if (spin != 0) {
			pose.translate(0, -H * scale / 2F);
			pose.rotate((float) Math.toRadians(spin));
			pose.translate(0, H * scale / 2F);
		}
		pose.scale(1F / squash * 0.5F + 0.5F, squash);
		pose.translate(-size / 2F, -H * scale);
		drawCat(graphics, config.kittyCoat == null ? Coat.BLACK : config.kittyCoat, scale, now);
		pose.popMatrix();

		renderParticles(graphics, x, y, dt, scale);
		renderBubble(graphics, client.font, x, y, size, now);
	}

	private static void updateMood(Minecraft client, long now) {
		Vec3 pos = client.player.position();
		float yaw = client.player.getYRot();
		// Only moving or looking around counts: sitting in a menu for a minute is AFK enough for a cat
		if (lastPos == null || pos.distanceToSqr(lastPos) > 0.01 || Math.abs(yaw - lastYaw) > 1) {
			lastActive = now;
			lastPos = pos;
			lastYaw = yaw;
		}
		if (mood != Mood.IDLE && mood != Mood.SLEEP && now > moodUntil) {
			mood = Mood.IDLE;
		}
		if (mood == Mood.IDLE && now - lastActive > AFK_MS) {
			mood = Mood.SLEEP;
			moodStart = now;
		} else if (mood == Mood.SLEEP && now - lastActive < 1000) {
			mood = Mood.IDLE;
			say("*yawn*", 1500);
		}
		if (mood == Mood.IDLE && now > nextMeow) {
			nextMeow = now + 150_000 + ThreadLocalRandom.current().nextInt(150_000);
			say(ThreadLocalRandom.current().nextBoolean() ? "meow" : "mrrp?", 1500);
		}
	}

	private static void drawCat(GuiGraphicsExtractor graphics, Coat coat, int s, long now) {
		Eyes eyes = switch (mood) {
			case SLEEP -> Eyes.CLOSED;
			case HAPPY, PET -> Eyes.HAPPY;
			case ECSTATIC -> Eyes.STARS;
			case IDLE -> {
				if (now > nextBlink + 140) {
					nextBlink = now + 2500 + ThreadLocalRandom.current().nextInt(3500);
				}
				yield now >= nextBlink ? Eyes.CLOSED : Eyes.OPEN;
			}
		};
		// Tail swish: lazy when idle, fast when excited, still while asleep
		long period = switch (mood) {
			case SLEEP -> Long.MAX_VALUE;
			case HAPPY, PET -> 180;
			case ECSTATIC -> 110;
			case IDLE -> 900;
		};
		int[][] tail = period != Long.MAX_VALUE && (now / period) % 2 == 0 ? TAIL_UP : TAIL_DOWN;

		int[][] grid = new int[H][W];
		for (int r = 0; r < H; r++) {
			for (int c = 0; c < W; c++) {
				grid[r][c] = switch (SPRITE[r].charAt(c)) {
					case 'B' -> coat.body;
					case 'D' -> coat.shade;
					case 'C' -> coat.tuft;
					case 'F' -> coat.paws;
					case 'P' -> r >= 6 ? NOSE : INNER_EAR;
					case 'E' -> coat.eye;
					case 'W' -> 0xFFFFFF;
					default -> -1;
				};
			}
		}
		for (int[] p : tail) {
			grid[p[0]][p[1]] = coat.body;
		}
		applyEyes(grid, coat, eyes, now);
		if (mood == Mood.HAPPY || mood == Mood.ECSTATIC) {
			grid[7][6] = MOUTH;
			grid[7][7] = MOUTH;
		}

		// Outline: every empty pixel touching the cat
		for (int r = -1; r <= H; r++) {
			for (int c = -1; c <= W; c++) {
				if (filled(grid, r, c)) {
					continue;
				}
				if (filled(grid, r - 1, c) || filled(grid, r + 1, c) || filled(grid, r, c - 1) || filled(grid, r, c + 1)) {
					graphics.fill(c * s, r * s, c * s + s, r * s + s, 0xFF000000 | coat.outline);
				}
			}
		}
		for (int r = 0; r < H; r++) {
			for (int c = 0; c < W; c++) {
				if (grid[r][c] != -1) {
					graphics.fill(c * s, r * s, c * s + s, r * s + s, 0xFF000000 | grid[r][c]);
				}
			}
		}
	}

	private static boolean filled(int[][] grid, int r, int c) {
		return r >= 0 && r < H && c >= 0 && c < W && grid[r][c] != -1;
	}

	private static void applyEyes(int[][] grid, Coat coat, Eyes eyes, long now) {
		int line = coat == Coat.BLACK ? 0x8A7090 : coat.outline;
		for (int[][] eye : new int[][][] {LEFT_EYE, RIGHT_EYE}) {
			int r = eye[0][0];
			int c = eye[0][1];
			switch (eyes) {
				case OPEN -> {
				}
				case CLOSED -> {
					for (int[] p : eye) {
						grid[p[0]][p[1]] = coat.body;
					}
					grid[r + 1][c] = line;
					grid[r + 1][c + 1] = line;
				}
				case HAPPY -> {
					// ^ ^
					for (int[] p : eye) {
						grid[p[0]][p[1]] = coat.body;
					}
					grid[r + 1][c - 1] = line;
					grid[r][c] = line;
					grid[r][c + 1] = line;
					grid[r + 1][c + 2] = line;
				}
				case STARS -> {
					// Sparkly eyes that flash between pink and gold
					int sparkle = (now / 120) % 2 == 0 ? 0xFF4FA3 : 0xFFD23A;
					for (int[] p : eye) {
						grid[p[0]][p[1]] = sparkle;
					}
					grid[r][c + 1] = 0xFFFFFF;
				}
			}
		}
	}

	private static void spawnHeart(float spread) {
		ThreadLocalRandom random = ThreadLocalRandom.current();
		int scale = Mth.clamp(KittyConfig.get().kittyScale, 1, 6);
		particles.add(new Particle(Particle.Kind.HEART, W * scale * (0.2F + random.nextFloat() * 0.6F), H * scale * 0.2F,
				random.nextFloat() * 16 - 8, -18 - random.nextFloat() * 12, 1.6F));
	}

	private static void spawnSparkle() {
		ThreadLocalRandom random = ThreadLocalRandom.current();
		int scale = Mth.clamp(KittyConfig.get().kittyScale, 1, 6);
		// Around the cat rather than over its face
		float side = random.nextBoolean() ? -0.25F + random.nextFloat() * 0.3F : 0.95F + random.nextFloat() * 0.3F;
		particles.add(new Particle(Particle.Kind.SPARKLE, W * scale * side, H * scale * random.nextFloat(),
				random.nextFloat() * 60 - 30, -random.nextFloat() * 50, 0.8F));
	}

	private static void renderParticles(GuiGraphicsExtractor graphics, int x, int y, float dt, int scale) {
		Font font = Minecraft.getInstance().font;
		Iterator<Particle> it = particles.iterator();
		while (it.hasNext()) {
			Particle p = it.next();
			p.life -= dt;
			if (p.life <= 0) {
				it.remove();
				continue;
			}
			p.x += p.vx * dt;
			p.y += p.vy * dt;
			float alpha = Math.min(p.life / 0.5F, 1F);
			int px = x + (int) p.x;
			int py = y + (int) p.y;
			switch (p.kind) {
				case HEART -> {
					int s = Math.max(1, scale / 2);
					for (int r = 0; r < HEART.length; r++) {
						for (int c = 0; c < HEART[r].length(); c++) {
							if (HEART[r].charAt(c) == 'X') {
								graphics.fill(px + c * s, py + r * s, px + c * s + s, py + r * s + s, argb(alpha, 0xFF4F8F));
							}
						}
					}
				}
				case SPARKLE -> {
					int color = Mth.hsvToRgb((p.life * 2) % 1F, 0.6F, 1F);
					graphics.fill(px, py, px + scale, py + scale, argb(alpha, color));
				}
				case ZZZ -> graphics.text(font, p.life > 1.2F ? "z" : "Z", px, py, argb(alpha, 0xC8C8FF), true);
			}
		}
	}

	private static void renderBubble(GuiGraphicsExtractor graphics, Font font, int x, int y, int size, long now) {
		if (bubble == null || now > bubbleUntil) {
			return;
		}
		int w = font.width(bubble) + 8;
		int bx = Mth.clamp(x + size / 2 - w / 2, 2, graphics.guiWidth() - w - 2);
		int by = y - 18 - (mood == Mood.ECSTATIC ? 10 : 0);
		graphics.fill(bx, by, bx + w, by + 13, 0xF0FFFFFF);
		graphics.outline(bx, by, w, 13, 0xFF222222);
		// Little tail on the bubble pointing at the cat
		graphics.fill(x + size / 2 - 1, by + 13, x + size / 2 + 2, by + 15, 0xF0FFFFFF);
		graphics.text(font, bubble, bx + 4, by + 3, mood == Mood.ECSTATIC ? 0xFFFF2F8F : 0xFF222222, false);
	}

	private static int argb(float alpha, int rgb) {
		return (int) (Mth.clamp(alpha, 0, 1) * 255) << 24 | rgb & 0xFFFFFF;
	}

	private static final class Particle {
		enum Kind { HEART, SPARKLE, ZZZ }

		final Kind kind;
		float x;
		float y;
		final float vx;
		final float vy;
		float life;

		Particle(Kind kind, float x, float y, float vx, float vy, float life) {
			this.kind = kind;
			this.x = x;
			this.y = y;
			this.vx = vx;
			this.vy = vy;
			this.life = life;
		}
	}
}
