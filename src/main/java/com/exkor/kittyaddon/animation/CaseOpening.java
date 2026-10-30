package com.exkor.kittyaddon.animation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.kitty.Kitty;
import com.exkor.kittyaddon.render.Cosmetics;
import com.exkor.kittyaddon.kitty.KittySounds;
import com.exkor.kittyaddon.skyblock.DropChances;
import com.exkor.kittyaddon.skyblock.DropLog;
import com.exkor.kittyaddon.skyblock.LootSource;
import com.exkor.kittyaddon.skyblock.Prices;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;

/**
 * CS:GO style case opening for dungeon chest rewards:
 * <ol>
 * <li>Intro: a metal case, a key slides into the lock and turns, the lid lifts with light spilling out</li>
 * <li>Spin: a reel of the floor's (or Kuudra tier's) loot accelerates right to left, then slows down with ticks pitched to its speed.
 * Every card except the winner is a random weighted pick; gold (rare special) cards flash as they pass the marker</li>
 * <li>Stop: hard stop with an impact sound and a camera jolt, then the winning card glows</li>
 * <li>Reveal: the item flies out of its card into the foreground on a turntable spin, glowing in its grade color,
 * with a grade tag, its name, a StatTrak™ count of how many you've had, odds and price. Gold items get a golden
 * flare, a particle burst and a longer, bigger zoom</li>
 * </ol>
 */
public final class CaseOpening {
	/** Cards to the left of the marker when the spin starts, so a full-width reel is filled from the start. */
	private static final int LEAD = 24;
	/** Cards the reel travels past before stopping. */
	private static final int TRAVEL = 42;
	private static final int WINNER_INDEX = LEAD + TRAVEL;
	/** Plus enough after the winner to fill the right side when it stops. */
	private static final int CARDS = WINNER_INDEX + LEAD + 1;
	private static final int CARD_WIDTH = 50;
	private static final int CARD_HEIGHT = 58;
	private static final int STRIDE = CARD_WIDTH + 4;
	private static final long INTRO_MS = 1600;
	private static final long SETTLE_MS = 300;
	private static final long HOLD_MS = 450;
	private static final long REVEAL_MS = 3400;
	private static final long GOLD_REVEAL_MS = 4600;
	private static final long FADE_MS = 500;
	/** Fraction of the spin spent speeding up before the long slowdown. */
	private static final float SPIN_UP = 0.1F;
	private static final int MAX_QUEUED = 3;

	private static final int GOLD = Grades.GOLD;
	/** Case and reel theme: black with pink. */
	private static final int THEME_PINK = 0xFF4FA3;
	private static final int THEME_PINK_DARK = 0x9C1F5E;
	private static final int THEME_PINK_PALE = 0xFFB3D9;

	private static final Deque<CaseOpening> queue = new ArrayDeque<>();
	private static CaseOpening current;

	private final LootSource source;
	private final String winnerName;
	private final DropTier tier;
	private final String subtitle;
	private final String priceId;
	private final boolean winnerGold;
	private final List<Card> cards = new ArrayList<>();
	/** Where in the winning card the reel stops before snapping to center, like CS:GO's off-center landings. */
	private final float landingJitter;
	private final long introMs = KittyConfig.get().caseIntro ? INTRO_MS : 0;
	private final long spinMs = (long) (KittyConfig.get().spinSeconds * 1000);
	private final long revealMs;
	private final List<Spark> sparks = new ArrayList<>();
	private ItemStack winnerStack;
	private int statTrak;
	private long startMs;
	private long lastFrameMs;
	private float lastOffset = Float.NaN;
	private int lastTickIndex = -1;
	private int lastFlashIndex = -1;
	private boolean keyClicked;
	private boolean lidOpened;
	private boolean landed;
	private boolean revealed;

	private record Card(ItemStack stack, int color, boolean gold) {
	}

	private CaseOpening(LootSource source, String winnerName, DropTier tier, String subtitle, String priceId) {
		this.source = source;
		this.winnerName = winnerName;
		this.tier = tier;
		this.subtitle = subtitle;
		this.priceId = priceId;
		this.winnerGold = Grades.isGold(winnerName);
		this.revealMs = winnerGold ? GOLD_REVEAL_MS : REVEAL_MS;
		this.landingJitter = (ThreadLocalRandom.current().nextFloat() - 0.5F) * CARD_WIDTH * 0.8F;
	}

	/**
	 * Queues a case opening that lands on {@code item}. The item's chat color isn't used: the reveal is colored
	 * by its CS:GO grade instead.
	 */
	public static CaseOpening open(LootSource source, String item, DropTier tier, int itemColor, String subtitle, String priceId) {
		if (queue.size() >= MAX_QUEUED) {
			queue.pollFirst();
		}
		CaseOpening opening = new CaseOpening(source, item, tier, subtitle, priceId);
		queue.addLast(opening);
		return opening;
	}

	/** Whether the reel has stopped on the item. */
	public boolean hasLanded() {
		return landed;
	}

	/** Whether the whole sequence, including the reveal, has finished. */
	public boolean isDone() {
		return startMs != 0 && elapsed() > totalMs();
	}

	/** First click: straight to the stop. Second click (during the reveal): end it. */
	public void skip() {
		if (startMs == 0) {
			return;
		}
		long stop = introMs + spinMs;
		long t = elapsed();
		if (t < stop) {
			startMs = Util.getMillis() - stop;
			keyClicked = true;
			lidOpened = true;
			lastTickIndex = -1;
		} else if (t > stop + SETTLE_MS) {
			startMs = Util.getMillis() - totalMs() - 1;
		}
	}

	/** Whether a case opening is showing or waiting to. */
	public static boolean isActive() {
		return current != null && !current.isDone() || !queue.isEmpty();
	}

	public static void render(GuiGraphicsExtractor graphics) {
		if (current == null || current.isDone()) {
			current = queue.pollFirst();
			if (current == null) {
				return;
			}
			current.start();
		}
		current.draw(graphics);
	}

	private long elapsed() {
		return Util.getMillis() - startMs;
	}

	private long totalMs() {
		return introMs + spinMs + SETTLE_MS + HOLD_MS + revealMs;
	}

	private void start() {
		startMs = Util.getMillis();
		lastFrameMs = startMs;
		ThreadLocalRandom random = ThreadLocalRandom.current();

		// Weight fillers by rarity so cheap loot is common and big items are rare: 1 / meter score for dungeons,
		// the chance per chest for Kuudra
		Map<String, ? extends Number> pool = source.pool(winnerName);
		List<String> names = new ArrayList<>(pool.keySet());
		boolean kuudra = source.poolIsChance();
		double[] weights = names.stream()
				.mapToDouble(name -> kuudra ? pool.get(name).doubleValue() : 1.0 / Math.max(pool.get(name).doubleValue(), 1))
				.toArray();
		double total = 0;
		for (double weight : weights) {
			total += weight;
		}

		for (int i = 0; i < CARDS; i++) {
			if (i == WINNER_INDEX || names.isEmpty()) {
				cards.add(card(winnerName, null));
				continue;
			}
			double roll = random.nextDouble() * total;
			int pick = 0;
			while (pick < names.size() - 1 && (roll -= weights[pick]) > 0) {
				pick++;
			}
			String name = names.get(pick);
			cards.add(card(name, kuudra ? DropTier.fromChance(pool.get(name).doubleValue())
					: DropTier.fromMeterScore(pool.get(name).longValue())));
		}

		winnerStack = cards.get(WINNER_INDEX).stack();
		// Counts this drop too: ChestReveal logs before the reel starts
		statTrak = (int) DropLog.read().stream().filter(e -> winnerName.equals(e.item())).count();

		if (KittySounds.enabled() && introMs > 0) {
			KittySounds.play(KittySounds.Cue.CASE_APPEAR, 0);
		} else {
			play(SoundEvents.VAULT_OPEN_SHUTTER, 0.8F, introMs > 0 ? 0.5F : 0F);
		}
	}

	/** @param cardTier the card's grade, or {@code null} for the winner (uses the drop's tier) */
	private Card card(String name, DropTier cardTier) {
		boolean gold = Grades.isGold(name);
		int color = gold ? GOLD : Grades.color(cardTier != null ? cardTier : tier);
		return new Card(DropChances.createStack(name), color, gold);
	}


	private void draw(GuiGraphicsExtractor graphics) {
		long now = Util.getMillis();
		long t = now - startMs;
		float dt = Math.min((now - lastFrameMs) / 1000F, 0.1F);
		lastFrameMs = now;

		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		long stop = introMs + spinMs;
		long revealStart = stop + SETTLE_MS + HOLD_MS;
		float fadeOut = Mth.clamp((totalMs() - t) / (float) FADE_MS, 0F, 1F);

		drawVignette(graphics, width, height, fadeOut);

		if (t < introMs) {
			drawIntro(graphics, width, height, t);
		}
		if (t >= introMs - 300 && t < revealStart + 400) {
			float reelFade = t < revealStart ? 1F : 1F - (t - revealStart) / 400F;
			drawReel(graphics, width, height, t, stop, reelFade);
		}
		if (t >= revealStart) {
			if (!revealed) {
				revealed = true;
				onReveal(width, height);
			}
			drawReveal(graphics, width, height, t - revealStart, fadeOut, dt);
		}
	}

	// ---- Intro: case, key, lid ----------------------------------------------------------------------------

	/**
	 * A CS:GO style weapon case: chamfered slate body with an orange stripe, corner bumpers, side latches, a
	 * floor emblem and a lock on the right where the key goes in.
	 */
	private void drawIntro(GuiGraphicsExtractor graphics, int width, int height, long t) {
		introSounds(t);
		if (KittyConfig.get().kittyCase) {
			drawKittyIntro(graphics, width, height, t);
			return;
		}
		float cx = width / 2F;
		float cy = height * 0.5F;
		float appear = easeOutBack(Math.min(t / 350F, 1F));
		float leave = t > introMs - 300 ? 1F - (t - (introMs - 300)) / 300F : 1F;
		Matrix3x2fStack pose = graphics.pose();
		Font font = Minecraft.getInstance().font;

		pose.pushMatrix();
		pose.translate(cx, cy);
		pose.scale(appear * (0.9F + 0.1F * leave), appear * (0.9F + 0.1F * leave));

		int w = 84;
		int h = 46;
		int lidH = 16;
		int lockX = 58;
		int lockY = 15;
		int alpha = (int) (255 * Mth.clamp(leave, 0F, 1F));

		// Floor shadow
		graphics.fillGradient(-w - 30, h, w + 30, h + 24, a(alpha * 0.7F, 0x000000), a(0, 0x000000));

		// Light from inside once the lid lifts
		float lid = t < 850 ? 0F : easeOutCubic(Math.min((t - 850) / 450F, 1F));
		if (lid > 0) {
			graphics.fillGradient(-w + 6, -h + lidH - (int) (lid * 26), w - 6, -h + lidH + 2,
					a(alpha * 0.9F * lid, 0xFFF2C0), a(0, 0xFFF2C0));
		}

		// Body
		chamfer(graphics, -w, -h + lidH, w, h, 6, a(alpha, 0x1E1B21), a(alpha, 0x09080A));
		graphics.fill(-w + 3, -h + lidH + 2, w - 3, -h + lidH + 3, a(alpha * 0.5F, 0x3C3642));
		// Orange stripe
		graphics.fill(-w, 0, w, 7, a(alpha, THEME_PINK));
		graphics.fill(-w, 7, w, 8, a(alpha, THEME_PINK_DARK));
		// Corner bumpers
		for (int bx : new int[] {-w, w - 9}) {
			for (int by : new int[] {-h + lidH, h - 9}) {
				graphics.fill(bx, by, bx + 9, by + 9, a(alpha, THEME_PINK));
			}
		}
		// Side latches
		for (int lx : new int[] {-w - 3, w - 3}) {
			graphics.fill(lx, -4, lx + 6, 12, a(alpha, THEME_PINK_PALE));
			graphics.fill(lx + 2, -1, lx + 4, 9, a(alpha, THEME_PINK_DARK));
		}
		// Emblem with the floor
		chamfer(graphics, -17, -17, 17, 17, 4, a(alpha, 0x0B0A0C), a(alpha, 0x050405));
		graphics.outline(-17, -13, 34, 26, a(alpha, THEME_PINK));
		String emblem = source.emblem();
		pose.pushMatrix();
		pose.scale(2F, 2F);
		graphics.centeredText(font, emblem, 0, -4, a(alpha, THEME_PINK));
		pose.popMatrix();
		pose.pushMatrix();
		pose.translate(-w + 14, -h + lidH + 8);
		pose.scale(0.75F, 0.75F);
		graphics.text(font, "KITTY CASE", 0, 0, a(alpha * 0.7F, THEME_PINK_PALE), false);
		pose.popMatrix();

		// Lock plate
		graphics.fill(lockX - 8, lockY - 8, lockX + 8, lockY + 8, a(alpha, 0x3A3440));
		graphics.outline(lockX - 8, lockY - 8, 16, 16, a(alpha, THEME_PINK));

		// Key: slides in over the plate until its tip reaches the keyhole, then makes a quarter turn around its own
		// length (the head flattens as it turns edge-on)
		if (t < 1250) {
			float slide = easeOutCubic(Mth.clamp((t - 250) / 450F, 0F, 1F));
			float turn = easeOutCubic(Mth.clamp((t - 720) / 180F, 0F, 1F));
			pose.pushMatrix();
			pose.translate(lockX + (1F - slide) * 120F, lockY);
			pose.scale(1F, Math.max(Mth.cos(turn * Mth.HALF_PI), 0.22F));
			graphics.fill(0, -1, 22, 2, a(alpha, THEME_PINK));
			graphics.fill(16, 2, 18, 4, a(alpha, THEME_PINK));
			graphics.fill(22, -6, 34, 6, a(alpha, THEME_PINK));
			graphics.fill(26, -2, 30, 2, a(alpha, 0x09080A));
			pose.popMatrix();
		}

		// Keyhole on top, so the key's tip disappears into it
		graphics.fill(lockX - 2, lockY - 4, lockX + 2, lockY + 4, a(alpha, 0x000000));
		graphics.fill(lockX - 3, lockY - 2, lockX + 3, lockY + 2, a(alpha, 0x000000));

		// Lid lifting off the top, with the carry handle
		pose.pushMatrix();
		pose.translate(0, -lid * 26);
		chamfer(graphics, -w, -h, w, -h + lidH, 6, a(alpha, 0x29252D), a(alpha, 0x141216));
		graphics.fill(-w + 6, -h + lidH - 1, w - 6, -h + lidH, a(alpha, THEME_PINK_DARK));
		graphics.fill(-22, -h - 7, 22, -h - 3, a(alpha, THEME_PINK));
		graphics.fill(-22, -h - 3, -18, -h, a(alpha, THEME_PINK));
		graphics.fill(18, -h - 3, 22, -h, a(alpha, THEME_PINK));
		// The kitty rides the lid...
		if (t < 850) {
			Kitty.drawCameo(graphics, -w + 34, -h - 7, 2, false, false, t, leave);
		}
		pose.popMatrix();

		// ...and hops down beside the case when it opens
		if (t >= 850) {
			float jump = easeOutCubic(Math.min((t - 850) / 400F, 1F));
			float jx = Mth.lerp(jump, -w + 34, -w - 30);
			float jy = Mth.lerp(jump, -h - 7 - lid * 26, h) - Mth.sin(jump * Mth.PI) * 30;
			Kitty.drawCameo(graphics, jx, jy, 2, false, false, t, leave);
		}

		pose.popMatrix();

		graphics.centeredText(font, source.title(), (int) cx, (int) (cy - 84), a(alpha * 0.8F, THEME_PINK_PALE));

	}

	/** Key click at 700ms, lid at 850ms, for both case styles. */
	private void introSounds(long t) {
		if (!keyClicked && t >= 700) {
			keyClicked = true;
			if (KittySounds.enabled()) {
				KittySounds.play(KittySounds.Cue.KEY_IN, 0);
			} else {
				play(SoundEvents.LEVER_CLICK, 1.7F, 0.5F);
				play(SoundEvents.VAULT_INSERT_ITEM, 1.0F, 0.6F);
			}
		}
		if (!lidOpened && t >= 850) {
			lidOpened = true;
			if (KittySounds.enabled()) {
				KittySounds.play(KittySounds.Cue.LID_OPEN, 0);
			} else {
				play(SoundEvents.IRON_TRAPDOOR_OPEN, 0.7F, 0.6F);
				play(SoundEvents.CHEST_OPEN, 1.2F, 0.4F);
			}
		}
	}

	/**
	 * The kitty case: a black box with a cat face on the front (eyes that blink, then go ^ ^ when it opens), whiskers,
	 * paws, a swishing tail, cat ears on the lid, a collar with a bell for a lock and a fish for a key.
	 */
	private void drawKittyIntro(GuiGraphicsExtractor graphics, int width, int height, long t) {
		float cx = width / 2F;
		float cy = height * 0.5F;
		float appear = easeOutBack(Math.min(t / 350F, 1F));
		float leave = t > introMs - 300 ? 1F - (t - (introMs - 300)) / 300F : 1F;
		Matrix3x2fStack pose = graphics.pose();
		Font font = Minecraft.getInstance().font;

		pose.pushMatrix();
		pose.translate(cx, cy);
		pose.scale(appear * (0.9F + 0.1F * leave), appear * (0.9F + 0.1F * leave));

		int w = 84;
		int h = 46;
		int lidH = 16;
		int alpha = (int) (255 * Mth.clamp(leave, 0F, 1F));
		int fur = 0x1E1B21;
		int furDark = 0x09080A;
		float lid = t < 850 ? 0F : easeOutCubic(Math.min((t - 850) / 450F, 1F));

		graphics.fillGradient(-w - 30, h, w + 30, h + 24, a(alpha * 0.7F, 0x000000), a(0, 0x000000));
		if (lid > 0) {
			graphics.fillGradient(-w + 6, -h + lidH - (int) (lid * 26), w - 6, -h + lidH + 2,
					a(alpha * 0.9F * lid, 0xFFD6EA), a(0, 0xFFD6EA));
		}

		// Tail curling up out of the right side, swishing
		float swish = Mth.sin(t / 160F) * 6F;
		for (int i = 0; i < 14; i++) {
			float p = i / 13F;
			int tx = (int) (w - 2 + p * 22 + Mth.sin(p * 2.2F) * 4);
			int ty = (int) (20 - p * 46 + Mth.sin(p * 3F) * swish * p);
			graphics.fill(tx, ty, tx + 7, ty + 7, a(alpha, i > 10 ? THEME_PINK : fur));
		}

		// Body
		chamfer(graphics, -w, -h + lidH, w, h, 8, a(alpha, fur), a(alpha, furDark));

		// Face: blinking eyes that turn into happy ^ ^ once the lid opens
		boolean blink = t > 380 && t < 470;
		for (int side : new int[] {-1, 1}) {
			int ex = side * 30;
			int ey = -8;
			// Blush
			graphics.fill(ex - 10 + side * 4, ey + 14, ex + 10 + side * 4, ey + 19, a(alpha * 0.45F, THEME_PINK));
			if (lid > 0) {
				for (int i = 0; i < 6; i++) {
					graphics.fill(ex - 7 + i, ey + 6 - i, ex - 5 + i, ey + 8 - i, a(alpha, THEME_PINK_PALE));
					graphics.fill(ex + 5 - i, ey + 6 - i, ex + 7 - i, ey + 8 - i, a(alpha, THEME_PINK_PALE));
				}
			} else if (blink) {
				graphics.fill(ex - 8, ey + 4, ex + 8, ey + 6, a(alpha, THEME_PINK_PALE));
			} else {
				graphics.fill(ex - 8, ey - 4, ex + 8, ey + 10, a(alpha, 0xC8F25A));
				graphics.fill(ex - 6, ey - 6, ex + 6, ey + 12, a(alpha, 0xC8F25A));
				// Slit pupils glancing at the key, then back
				int look = t < 700 ? 2 : 0;
				graphics.fill(ex - 1 + look, ey - 4, ex + 2 + look, ey + 10, a(alpha, 0x111111));
				graphics.fill(ex - 5, ey - 3, ex - 3, ey - 1, a(alpha, 0xFFFFFF));
			}
		}
		// Nose and w mouth
		for (int i = 0; i < 4; i++) {
			graphics.fill(-4 + i, 6 + i, 4 - i, 7 + i, a(alpha, THEME_PINK));
		}
		graphics.fill(-5, 11, -3, 13, a(alpha, THEME_PINK_PALE));
		graphics.fill(-3, 13, -1, 14, a(alpha, THEME_PINK_PALE));
		graphics.fill(-1, 11, 1, 13, a(alpha, THEME_PINK_PALE));
		graphics.fill(1, 13, 3, 14, a(alpha, THEME_PINK_PALE));
		graphics.fill(3, 11, 5, 13, a(alpha, THEME_PINK_PALE));
		// Whiskers poking out past the sides
		for (int side : new int[] {-1, 1}) {
			for (int i = 0; i < 3; i++) {
				int wy = 4 + i * 5;
				for (int seg = 0; seg < 5; seg++) {
					int x0 = side < 0 ? -w + 18 - seg * 8 : w - 26 + seg * 8;
					int y0 = wy + (i - 1) * seg;
					graphics.fill(x0, y0, x0 + 8, y0 + 1, a(alpha * 0.8F, 0xE8E0F0));
				}
			}
		}
		// Collar with a bell (the lock) and a name tag with the floor
		graphics.fill(-w + 4, 22, w - 4, 27, a(alpha, THEME_PINK));
		graphics.fill(-w + 4, 27, w - 4, 28, a(alpha, THEME_PINK_DARK));
		int bellX = 44;
		graphics.fill(bellX - 6, 25, bellX + 6, 37, a(alpha, 0xFFC233));
		graphics.fill(bellX - 4, 23, bellX + 4, 39, a(alpha, 0xFFC233));
		graphics.fill(bellX - 2, 30, bellX + 2, 33, a(alpha, 0x5A3A00));
		graphics.fill(-12, 28, 12, 42, a(alpha, 0xE8E0F0));
		graphics.outline(-12, 28, 24, 14, a(alpha, THEME_PINK_DARK));
		pose.pushMatrix();
		pose.translate(0, 31);
		graphics.centeredText(font, source.emblem(), 0, 0, a(alpha, 0x3A2048));
		pose.popMatrix();
		// Front paws
		for (int side : new int[] {-1, 1}) {
			int px = side * 52;
			graphics.fill(px - 10, h - 6, px + 10, h + 4, a(alpha, 0xE8E0F0));
			graphics.fill(px - 8, h - 8, px + 8, h + 6, a(alpha, 0xE8E0F0));
			for (int toe = -1; toe <= 1; toe++) {
				graphics.fill(px + toe * 5, h - 4, px + toe * 5 + 1, h + 2, a(alpha, 0xB8A8C0));
			}
		}

		// Fish-shaped key swimming into the bell, then a quarter turn
		if (t < 1250) {
			float slide = easeOutCubic(Mth.clamp((t - 250) / 450F, 0F, 1F));
			float turn = easeOutCubic(Mth.clamp((t - 720) / 180F, 0F, 1F));
			pose.pushMatrix();
			pose.translate(bellX + (1F - slide) * 120F, 31);
			pose.scale(1F, Math.max(Mth.cos(turn * Mth.HALF_PI), 0.22F));
			graphics.fill(0, -1, 10, 2, a(alpha, 0x8AD8FF));
			graphics.fill(10, -5, 24, 6, a(alpha, 0x8AD8FF));
			graphics.fill(12, -7, 22, 8, a(alpha, 0x8AD8FF));
			graphics.fill(24, -1, 26, 2, a(alpha, 0x8AD8FF));
			graphics.fill(26, -6, 30, 7, a(alpha, 0x5AB0E0));
			graphics.fill(13, -3, 15, -1, a(alpha, 0x111111));
			pose.popMatrix();
		}

		// Lid with cat ears, lifting off
		pose.pushMatrix();
		pose.translate(0, -lid * 26);
		for (int ear : new int[] {-w + 14, w - 38}) {
			for (int row = 0; row < 14; row++) {
				int half = row + 2;
				graphics.fill(ear + 12 - half, -h - 14 + row, ear + 12 + half, -h - 13 + row, a(alpha, 0x29252D));
				if (row > 4) {
					graphics.fill(ear + 12 - half + 4, -h - 14 + row, ear + 12 + half - 4, -h - 13 + row, a(alpha, THEME_PINK));
				}
			}
		}
		chamfer(graphics, -w, -h, w, -h + lidH, 8, a(alpha, 0x29252D), a(alpha, 0x141216));
		graphics.fill(-w + 6, -h + lidH - 1, w - 6, -h + lidH, a(alpha, THEME_PINK_DARK));
		pose.pushMatrix();
		pose.translate(0, -h + 5);
		pose.scale(0.75F, 0.75F);
		graphics.centeredText(font, "KITTY CASE", 0, 0, a(alpha * 0.8F, THEME_PINK_PALE));
		pose.popMatrix();
		if (t < 850) {
			Kitty.drawCameo(graphics, -w + 34, -h - 7, 2, false, false, t, leave);
		}
		pose.popMatrix();

		if (t >= 850) {
			float jump = easeOutCubic(Math.min((t - 850) / 400F, 1F));
			float jx = Mth.lerp(jump, -w + 34, -w - 30);
			float jy = Mth.lerp(jump, -h - 7 - lid * 26, h) - Mth.sin(jump * Mth.PI) * 30;
			Kitty.drawCameo(graphics, jx, jy, 2, false, false, t, leave);
		}

		pose.popMatrix();
		graphics.centeredText(font, source.title(), (int) cx, (int) (cy - 96), a(alpha * 0.8F, THEME_PINK_PALE));
	}

	/** A rectangle with stepped (chamfered) corners, top color fading to bottom color. */
	private static void chamfer(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int c, int top, int bottom) {
		for (int i = 0; i < c; i++) {
			graphics.fill(x0 + c - i, y0 + i, x1 - c + i, y0 + i + 1, top);
			graphics.fill(x0 + c - i, y1 - i - 1, x1 - c + i, y1 - i, bottom);
		}
		graphics.fillGradient(x0, y0 + c, x1, y1 - c, top, bottom);
	}

	// ---- Spin --------------------------------------------------------------------------------------------

	private void drawReel(GuiGraphicsExtractor graphics, int width, int height, long t, long stop, float fade) {
		Minecraft client = Minecraft.getInstance();
		Font font = client.font;
		int panelWidth = width;
		int panelHeight = CARD_HEIGHT + 12;
		int centerX = width / 2;
		int centerY = height / 2;
		int left = 0;
		int top = centerY - panelHeight / 2;

		// Reel position: offset of the winner card's center from the marker, easing to 0. At the start card LEAD
		// sits under the marker with cards filling both sides of the screen.
		float winnerTravel = TRAVEL * STRIDE;
		float offset;
		long spinT = t - introMs;
		if (spinT < 0) {
			offset = winnerTravel;
		} else if (t < stop) {
			float p = spinT / (float) spinMs;
			offset = (winnerTravel + landingJitter) * (1F - spinCurve(p)) - landingJitter;
		} else {
			float p = Math.min((t - stop) / (float) SETTLE_MS, 1F);
			offset = -landingJitter * (1F - easeOutCubic(p));
		}
		float speed = Float.isNaN(lastOffset) ? 0F : Math.abs(lastOffset - offset);
		lastOffset = offset;
		// x of card i's center = marker + (i - WINNER_INDEX) * STRIDE + offset
		float firstCardCenter = centerX - WINNER_INDEX * STRIDE + offset;

		if (spinT >= 0 && spinT < 50 && KittyConfig.get().screenShake) {
			ScreenShake.trigger(0.35F, spinMs / 2);
		}
		playTick(centerX, firstCardCenter, speed);
		if (!landed && t >= stop) {
			landed = true;
			Kitty.react(winnerGold ? DropTier.RNGESUS : tier, winnerStack, winnerName, subtitle);
			Cosmetics.pulse(winnerGold ? DropTier.RNGESUS : tier);
			if (KittySounds.enabled()) {
				KittySounds.play(KittySounds.Cue.LAND, 0);
			} else {
				play(SoundEvents.ANVIL_LAND, 1.4F, 0.25F);
				play(SoundEvents.NOTE_BLOCK_BASEDRUM.value(), 0.6F, 0.9F);
			}
			if (KittyConfig.get().screenShake) {
				ScreenShake.trigger(1.4F, 350);
			}
		}

		float open = Mth.clamp((t - (introMs - 300)) / 300F, 0F, 1F);
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(centerX, centerY);
		pose.scale(1F, easeOutCubic(open) * fade);
		pose.translate(-centerX, -centerY);

		graphics.fill(0, top - 14, width, top + panelHeight + 2, 0xEE08070A);
		graphics.fill(0, top - 15, width, top - 14, 0xFF000000 | THEME_PINK);
		graphics.fill(0, top + panelHeight + 2, width, top + panelHeight + 3, 0xFF000000 | THEME_PINK);
		graphics.centeredText(font, source.title(), centerX, top - 11, 0xFF000000 | THEME_PINK_PALE);
		if (!landed && client.gui.screen() != null) {
			graphics.centeredText(font, "Click to skip", centerX, top + panelHeight + 6, 0xFF8A5C74);
		}

		graphics.enableScissor(left, top, left + panelWidth, top + panelHeight);
		for (int i = 0; i < cards.size(); i++) {
			float cardCenter = firstCardCenter + i * STRIDE;
			if (cardCenter + CARD_WIDTH < left || cardCenter - CARD_WIDTH > left + panelWidth) {
				continue;
			}
			// Gold cards flash as they pass under the marker
			float flash = 0F;
			Card card = cards.get(i);
			if (card.gold() && !landed) {
				flash = Math.max(0F, 1F - Math.abs(cardCenter - centerX) / (STRIDE * 0.75F));
				if (flash > 0.8F && lastFlashIndex != i) {
					lastFlashIndex = i;
					if (KittySounds.enabled()) {
						KittySounds.play(KittySounds.Cue.GOLD_PASS, 0);
					} else {
						play(SoundEvents.NOTE_BLOCK_CHIME.value(), 2F, 0.35F);
					}
				}
			}
			drawCard(graphics, card, Math.round(cardCenter) - CARD_WIDTH / 2, top + 6, landed && i == WINNER_INDEX, t, speed, flash);
		}
		graphics.disableScissor();

		// Edge falloff toward the screen sides, standing in for depth of field
		int falloff = width / 5;
		for (int i = 0; i < falloff; i += 2) {
			int alpha = (int) (0xE0 * Math.pow(1F - i / (float) falloff, 1.8));
			graphics.fill(left + i, top, left + i + 2, top + panelHeight, alpha << 24 | 0x08070A);
			graphics.fill(left + panelWidth - i - 2, top, left + panelWidth - i, top + panelHeight, alpha << 24 | 0x08070A);
		}

		// Center marker
		int marker = 0xFF000000 | THEME_PINK;
		graphics.fill(centerX - 1, top - 2, centerX + 1, top + panelHeight + 2, marker);
		for (int i = 0; i < 4; i++) {
			graphics.fill(centerX - 4 + i, top - 2 + i, centerX + 4 - i, top - 1 + i, marker);
			graphics.fill(centerX - 4 + i, top + panelHeight + 1 - i, centerX + 4 - i, top + panelHeight + 2 - i, marker);
		}
		pose.popMatrix();

		// The kitty watches the reel from below, and celebrates when it lands
		if (t >= introMs) {
			Kitty.drawCameo(graphics, centerX - 70, top + panelHeight + 36, 2, landed, winnerGold, t - stop, fade);
		}
	}

	private static void drawCard(GuiGraphicsExtractor graphics, Card card, int x, int y, boolean winner, long t, float speed, float flash) {
		int color = card.color();
		if (KittyConfig.get().kittyCase) {
			// Little cat ears on top of every card, in its grade color
			for (int ear : new int[] {x + 5, x + CARD_WIDTH - 15}) {
				for (int row = 0; row < 5; row++) {
					graphics.fill(ear + 5 - row - 1, y - 5 + row, ear + 5 + row + 1, y - 4 + row, 0xFF000000 | color);
					if (row >= 2) {
						graphics.fill(ear + 5 - row + 1, y - 5 + row, ear + 5 + row - 1, y - 4 + row, 0xFFFFD6EA);
					}
				}
			}
		}
		graphics.fill(x, y, x + CARD_WIDTH, y + CARD_HEIGHT, card.gold() ? 0xFF2E2716 : 0xFF141216);
		graphics.fillGradient(x, y + CARD_HEIGHT / 3, x + CARD_WIDTH, y + CARD_HEIGHT, 0x00000000, 0x60000000 | color & 0xFFFFFF);
		graphics.fill(x, y + CARD_HEIGHT - 3, x + CARD_WIDTH, y + CARD_HEIGHT, 0xFF000000 | color);

		// Motion streaks trailing the item while the reel is fast
		if (speed > 6F) {
			int streak = (int) Math.min(speed * 2.5F, 46F);
			int alpha = (int) Mth.clamp((speed - 6F) * 6F, 0F, 90F);
			int cy = y + CARD_HEIGHT / 2 - 2;
			graphics.fill(x + CARD_WIDTH / 2, cy - 6, x + CARD_WIDTH / 2 + streak, cy + 6, alpha << 24 | color & 0xFFFFFF);
			graphics.fill(x + CARD_WIDTH / 2, cy - 1, x + CARD_WIDTH / 2 + streak + 8, cy + 1, (alpha + 40) << 24 | 0xFFFFFF);
		}

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x + CARD_WIDTH / 2F - 16, y + CARD_HEIGHT / 2F - 18);
		pose.scale(2F, 2F);
		graphics.item(card.stack(), 0, 0);
		pose.popMatrix();

		if (card.gold()) {
			graphics.text(Minecraft.getInstance().font, "★", x + 3, y + 3, 0xFF000000 | GOLD, true);
		}
		if (flash > 0F) {
			graphics.fill(x, y, x + CARD_WIDTH, y + CARD_HEIGHT, (int) (flash * 0xA0) << 24 | 0xFFF0B0);
		}
		if (winner) {
			int glow = (int) (0x80 + 0x7F * (0.5F + 0.5F * Mth.sin(t / 120F)));
			graphics.outline(x - 1, y - 1, CARD_WIDTH + 2, CARD_HEIGHT + 2, glow << 24 | THEME_PINK);
			graphics.outline(x, y, CARD_WIDTH, CARD_HEIGHT, glow << 24 | THEME_PINK);
		}
	}

	/** Ticks each time a card passes the marker, pitched up with the reel's speed. */
	private void playTick(int markerX, float firstCardCenter, float speed) {
		int index = (int) Math.floor((markerX - firstCardCenter + STRIDE / 2F) / STRIDE);
		if (lastTickIndex != -1 && index != lastTickIndex && !landed) {
			if (KittySounds.enabled()) {
				KittySounds.play(KittySounds.Cue.TICK, speed);
			} else {
				play(SoundEvents.UI_BUTTON_CLICK.value(), 1.3F + Math.min(speed / 30F, 0.9F), 0.25F);
			}
		}
		lastTickIndex = index;
	}

	// ---- Reveal ------------------------------------------------------------------------------------------

	private void onReveal(int width, int height) {
		if (KittyConfig.get().sounds) {
			for (SoundInstance sound : tier.sounds()) {
				Minecraft.getInstance().getSoundManager().play(sound);
			}
		}
		if (winnerGold) {
			if (KittySounds.enabled()) {
				KittySounds.play(KittySounds.Cue.GOLD_REVEAL, 0);
			} else {
				play(SoundEvents.TOTEM_USE, 1.3F, 0.5F);
				play(SoundEvents.PLAYER_LEVELUP, 0.8F, 0.7F);
			}
			if (KittyConfig.get().screenShake) {
				ScreenShake.trigger(2.2F, 700);
			}
		}
		// Particle burst from where the item comes to rest, gold for rare specials
		ThreadLocalRandom random = ThreadLocalRandom.current();
		int count = winnerGold ? 160 : 50;
		int color = gradeColor();
		for (int i = 0; i < count; i++) {
			float angle = random.nextFloat() * Mth.TWO_PI;
			float speed = 60F + random.nextFloat() * (winnerGold ? 220F : 140F);
			sparks.add(new Spark(width / 2F, height * 0.36F, Mth.cos(angle) * speed, Mth.sin(angle) * speed - 40F,
					0.8F + random.nextFloat() * 1.2F, random.nextFloat() < 0.5F ? color : 0xFFF6D8));
		}
	}

	private void drawReveal(GuiGraphicsExtractor graphics, int width, int height, long rt, float fade, float dt) {
		Font font = Minecraft.getInstance().font;
		Matrix3x2fStack pose = graphics.pose();
		int color = gradeColor();
		float cx = width / 2F;
		float restY = height * 0.36F;
		float startY = height * 0.5F;
		float zoomMs = winnerGold ? 1000F : 700F;
		float p = Math.min(rt / zoomMs, 1F);
		float fly = easeOutBack(p);
		float backdrop = Math.min(rt / 300F, 1F) * fade;

		// Inventory-style dark backdrop, tinted at the bottom with the grade color
		graphics.fillGradient(0, 0, width, height, a(backdrop * 200, 0x0C0D10), a(backdrop * 220, mix(0x0C0D10, color, 0.25F)));

		if (winnerGold && rt < 500) {
			graphics.fill(0, 0, width, height, a((1F - rt / 500F) * 170 * fade, 0xFFE9A8));
		}

		// Glow that intensifies as the item settles
		float glow = Math.min(rt / 900F, 1F) * fade;
		float itemY = Mth.lerp(fly, startY, restY);
		pose.pushMatrix();
		pose.translate(cx, itemY);
		for (int i = 0; i < 4; i++) {
			float size = (winnerGold ? 34F : 26F) + i * 11F + Mth.sin(rt / 300F + i) * 2F;
			pose.pushMatrix();
			pose.rotate(rt / (1400F + i * 500F) * (i % 2 == 0 ? 1 : -1) + Mth.PI / 4);
			graphics.fill((int) -size, (int) -size, (int) size, (int) size, a(glow * (46 - i * 9), color));
			pose.popMatrix();
		}
		pose.popMatrix();

		drawSparks(graphics, dt, fade);

		// The item: flies up out of its card and grows, then turns slowly like a turntable
		// Shrinks away with the fade-out: item icons can't be faded, so they'd otherwise pop off at full size
		float scale = Mth.lerp(fly, 2F, winnerGold ? 8F : 6.5F) * easeOutCubic(fade);
		float turn = Mth.cos(rt / 900F * Mth.PI);
		pose.pushMatrix();
		pose.translate(cx, itemY);
		// Squash horizontally instead of mirroring: a negative scale can hide the item's back face
		pose.scale(scale * (p < 1F ? 1F : Math.max(Math.abs(turn), 0.12F)), scale);
		graphics.item(winnerStack, -8, -8);
		pose.popMatrix();

		// Text block below the item
		float textIn = easeOutCubic(Mth.clamp((rt - zoomMs * 0.6F) / 400F, 0F, 1F)) * fade;
		if (textIn <= 0F) {
			return;
		}
		int y = (int) (restY + (winnerGold ? 78 : 64) + (1F - textIn) * 10);
		String grade = gradeName();
		int tagWidth = font.width(grade) + 10;
		graphics.fill((int) cx - tagWidth / 2, y - 2, (int) cx + tagWidth / 2, y + 10, a(textIn * 220, color));
		graphics.centeredText(font, grade, (int) cx, y, a(textIn * 255, 0xFFFFFF));
		y += 16;

		pose.pushMatrix();
		pose.translate(cx, y);
		pose.scale(1.7F, 1.7F);
		graphics.centeredText(font, Component.literal(winnerName).withStyle(ChatFormatting.BOLD), 0, 0, a(textIn * 255, 0xFFFFFF));
		pose.popMatrix();
		y += 20;

		if (statTrak > 0) {
			graphics.centeredText(font, "StatTrak™ Drops: " + statTrak, (int) cx, y, a(textIn * 255, 0xCF6A32));
			y += 11;
		}
		if (subtitle != null && KittyConfig.get().showOdds) {
			graphics.centeredText(font, subtitle, (int) cx, y, a(textIn * 210, 0xBBBBBB));
			y += 11;
		}
		Double price = KittyConfig.get().showPrice ? Prices.get(priceId) : null;
		if (price != null) {
			graphics.centeredText(font, "Worth ~" + Prices.formatCoins(price) + " coins", (int) cx, y, a(textIn * 255, 0xFFAA00));
		}
	}

	private void drawSparks(GuiGraphicsExtractor graphics, float dt, float fade) {
		for (Spark s : sparks) {
			s.age += dt;
			if (s.age >= s.life) {
				continue;
			}
			s.vy += 110F * dt;
			s.vx *= 1F - 0.9F * dt;
			s.x += s.vx * dt;
			s.y += s.vy * dt;
			float alpha = (1F - s.age / s.life) * fade;
			int x = Math.round(s.x);
			int y = Math.round(s.y);
			graphics.fill(x - 1, y - 1, x + 1, y + 1, a(alpha * 255, s.color));
		}
	}

	/** Darkens the screen edges while the case is open. */
	private static void drawVignette(GuiGraphicsExtractor graphics, int width, int height, float fade) {
		int edge = Math.min(width, height) / 4;
		int alpha = (int) (150 * fade);
		graphics.fillGradient(0, 0, width, edge, alpha << 24, 0);
		graphics.fillGradient(0, height - edge, width, height, 0, alpha << 24);
		for (int i = 0; i < edge; i += 2) {
			int a = (int) (alpha * Math.pow(1F - i / (float) edge, 2));
			graphics.fill(i, 0, i + 2, height, a << 24);
			graphics.fill(width - i - 2, 0, width - i, height, a << 24);
		}
	}

	private int gradeColor() {
		return winnerGold ? GOLD : Grades.color(tier);
	}


	private String gradeName() {
		return winnerGold ? Grades.GOLD_NAME : Grades.name(tier);
	}

	private static void play(SoundEvent sound, float pitch, float volume) {
		if (volume > 0 && KittyConfig.get().sounds) {
			Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
		}
	}

	/** Speeds up over the first {@link #SPIN_UP} of the spin, then a long ease-out. Monotonic, 0 to 1. */
	private static float spinCurve(float p) {
		float warped = p < SPIN_UP ? p * p / (2 * SPIN_UP) : p - SPIN_UP / 2;
		return easeOutQuint(warped / (1F - SPIN_UP / 2));
	}

	private static int a(float alpha, int rgb) {
		return Mth.clamp((int) alpha, 0, 255) << 24 | rgb & 0xFFFFFF;
	}

	private static int mix(int from, int to, float amount) {
		int r = (int) Mth.lerp(amount, from >> 16 & 0xFF, to >> 16 & 0xFF);
		int g = (int) Mth.lerp(amount, from >> 8 & 0xFF, to >> 8 & 0xFF);
		int b = (int) Mth.lerp(amount, from & 0xFF, to & 0xFF);
		return r << 16 | g << 8 | b;
	}

	private static float easeOutQuint(float x) {
		float inv = 1F - x;
		return 1F - inv * inv * inv * inv * inv;
	}

	private static float easeOutCubic(float x) {
		float inv = 1F - x;
		return 1F - inv * inv * inv;
	}

	private static float easeOutBack(float x) {
		float c1 = 1.70158F;
		float c3 = c1 + 1F;
		float inv = x - 1F;
		return 1F + c3 * inv * inv * inv + c1 * inv * inv;
	}

	private static final class Spark {
		float x;
		float y;
		float vx;
		float vy;
		final float life;
		final int color;
		float age;

		Spark(float x, float y, float vx, float vy, float life, int color) {
			this.x = x;
			this.y = y;
			this.vx = vx;
			this.vy = vy;
			this.life = life;
			this.color = color;
		}
	}
}
