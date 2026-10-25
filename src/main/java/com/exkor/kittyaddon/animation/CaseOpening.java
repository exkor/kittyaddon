package com.exkor.kittyaddon.animation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.skyblock.DropChances;
import com.exkor.kittyaddon.skyblock.DropLog;
import com.exkor.kittyaddon.skyblock.DungeonLoot;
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
 * <li>Spin: a reel of the floor's loot accelerates right to left, then slows down with ticks pitched to its speed.
 * Gold (rare special) cards flash as they pass the marker, and one sits right after the winner as a near miss</li>
 * <li>Stop: hard stop with an impact sound and a camera jolt, then the winning card glows</li>
 * <li>Reveal: the item flies out of its card into the foreground on a turntable spin, glowing in its grade color,
 * with a grade tag, its name, a StatTrak™ count of how many you've had, odds and price. Gold items get a golden
 * flare, a particle burst and a longer, bigger zoom</li>
 * </ol>
 */
public final class CaseOpening {
	private static final int CARDS = 50;
	private static final int WINNER_INDEX = 42;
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

	/** CS:GO grade colors. */
	private static final int BLUE = 0x4B69FF;
	private static final int PURPLE = 0x8847FF;
	private static final int PINK = 0xD32CE6;
	private static final int RED = 0xEB4B4B;
	private static final int GOLD = 0xFFC233;
	/** Gold ("rare special") is for loot worth 100M+, or the very rarest by meter when prices aren't loaded. */
	private static final double GOLD_PRICE = 100_000_000;
	private static final long GOLD_METER = 800_000;

	private static final Deque<CaseOpening> queue = new ArrayDeque<>();
	private static CaseOpening current;

	private final String floor;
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

	private CaseOpening(String floor, String winnerName, DropTier tier, String subtitle, String priceId) {
		this.floor = floor;
		this.winnerName = winnerName;
		this.tier = tier;
		this.subtitle = subtitle;
		this.priceId = priceId;
		this.winnerGold = isGold(winnerName);
		this.revealMs = winnerGold ? GOLD_REVEAL_MS : REVEAL_MS;
		this.landingJitter = (ThreadLocalRandom.current().nextFloat() - 0.5F) * CARD_WIDTH * 0.8F;
	}

	/**
	 * Queues a case opening that lands on {@code item}. The item's chat color isn't used: the reveal is colored
	 * by its CS:GO grade instead.
	 */
	public static CaseOpening open(String floor, String item, DropTier tier, int itemColor, String subtitle, String priceId) {
		if (queue.size() >= MAX_QUEUED) {
			queue.pollFirst();
		}
		CaseOpening opening = new CaseOpening(floor, item, tier, subtitle, priceId);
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

		// Weight fillers by 1 / meter score so cheap loot is common and big items are rare teases
		Map<String, Long> pool = DungeonLoot.pool(floor, winnerName);
		List<String> names = new ArrayList<>(pool.keySet());
		double[] weights = names.stream().mapToDouble(name -> 1.0 / Math.max(pool.get(name), 1)).toArray();
		double total = 0;
		for (double weight : weights) {
			total += weight;
		}
		List<String> goldNames = names.stream().filter(CaseOpening::isGold).toList();

		for (int i = 0; i < CARDS; i++) {
			if (i == WINNER_INDEX || names.isEmpty()) {
				cards.add(card(winnerName, DropChances.get(winnerName) != null ? DropChances.get(winnerName).meter() : null));
				continue;
			}
			double roll = random.nextDouble() * total;
			int pick = 0;
			while (pick < names.size() - 1 && (roll -= weights[pick]) > 0) {
				pick++;
			}
			cards.add(card(names.get(pick), pool.get(names.get(pick))));
		}

		// Build tension: a couple of gold cards flash past early, and one stops just past the marker
		if (!goldNames.isEmpty()) {
			int[] teases = {8 + random.nextInt(10), 22 + random.nextInt(12), WINNER_INDEX + 1};
			for (int index : teases) {
				String name = goldNames.get(random.nextInt(goldNames.size()));
				if (!name.equals(winnerName) || index != WINNER_INDEX + 1) {
					cards.set(index, card(name, pool.get(name)));
				}
			}
		}

		winnerStack = cards.get(WINNER_INDEX).stack();
		// Counts this drop too: ChestReveal logs before the reel starts
		statTrak = (int) DropLog.read().stream().filter(e -> winnerName.equals(e.item())).count();

		play(SoundEvents.VAULT_OPEN_SHUTTER, 0.8F, introMs > 0 ? 0.5F : 0F);
	}

	private Card card(String name, Long meter) {
		boolean gold = isGold(name);
		int color = gold ? GOLD : gradeColor(meter != null ? DropTier.fromMeterScore(meter) : tier);
		return new Card(DropChances.createStack(name), color, gold);
	}

	private static boolean isGold(String name) {
		DropChances.DropInfo info = DropChances.get(name);
		if (info == null) {
			return false;
		}
		Double price = Prices.get(info.id());
		if (price != null) {
			return price >= GOLD_PRICE;
		}
		return info.meter() != null && info.meter() >= GOLD_METER;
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

	private void drawIntro(GuiGraphicsExtractor graphics, int width, int height, long t) {
		float cx = width / 2F;
		float cy = height * 0.58F;
		float appear = easeOutBack(Math.min(t / 350F, 1F));
		float leave = t > introMs - 300 ? 1F - (t - (introMs - 300)) / 300F : 1F;
		Matrix3x2fStack pose = graphics.pose();
		Font font = Minecraft.getInstance().font;

		pose.pushMatrix();
		pose.translate(cx, cy);
		pose.scale(appear * (0.9F + 0.1F * leave), appear * (0.9F + 0.1F * leave));

		int w = 70;
		int h = 36;
		int alpha = (int) (255 * Mth.clamp(leave, 0F, 1F));

		// Dark surface and the case's shadow
		graphics.fillGradient(-120, h, 120, h + 26, a(alpha * 0.8F, 0x1A1C20), a(0, 0x1A1C20));
		graphics.fill(-w + 6, h, w - 6, h + 5, a(alpha * 0.6F, 0x000000));

		// Lid: lifts and the light from inside spills out
		float lid = t < 850 ? 0F : easeOutCubic(Math.min((t - 850) / 450F, 1F));
		if (lid > 0) {
			graphics.fillGradient(-w + 4, -h + 14 - (int) (lid * 22), w - 4, -h + 16, a(alpha * 0.9F * lid, 0xFFF2C0), a(0, 0xFFF2C0));
		}
		// Body
		graphics.fillGradient(-w, -h + 14, w, h, a(alpha, 0x4C525B), a(alpha, 0x23262B));
		graphics.outline(-w, -h + 14, w * 2, h * 2 - 14, a(alpha, 0x101215));
		for (int i = 0; i < 3; i++) {
			graphics.fill(-w + 6, -h + 26 + i * 12, w - 6, -h + 27 + i * 12, a(alpha * 0.5F, 0x6A717C));
		}
		for (int sx : new int[] {-w + 4, w - 8}) {
			for (int sy : new int[] {-h + 18, h - 8}) {
				graphics.fill(sx, sy, sx + 4, sy + 4, a(alpha, 0x8A919C));
			}
		}
		// Lock plate with keyhole
		graphics.fill(-9, -4, 9, 12, a(alpha, 0xB08D3A));
		graphics.outline(-9, -4, 18, 16, a(alpha, 0x5A4518));
		graphics.fill(-1, 0, 1, 7, a(alpha, 0x000000));

		// Lid lifting off the top
		pose.pushMatrix();
		pose.translate(0, -lid * 22);
		graphics.fillGradient(-w, -h, w, -h + 14, a(alpha, 0x5A616B), a(alpha, 0x3A3F46));
		graphics.outline(-w, -h, w * 2, 14, a(alpha, 0x101215));
		graphics.fill(-14, -h - 5, 14, -h, a(alpha, 0x2C3036));
		pose.popMatrix();

		// Key: slides in from the right, clicks into the lock, then turns
		if (t < 1250) {
			float slide = easeOutCubic(Mth.clamp((t - 250) / 450F, 0F, 1F));
			float turn = easeOutBack(Mth.clamp((t - 720) / 180F, 0F, 1F));
			pose.pushMatrix();
			pose.translate(0, 4);
			pose.rotate(turn * Mth.HALF_PI);
			pose.translate(4 + (1F - slide) * 120F, 0);
			graphics.fill(0, -1, 26, 2, a(alpha, 0xF4C542));
			graphics.fill(4, 2, 7, 5, a(alpha, 0xF4C542));
			graphics.fill(10, 2, 12, 4, a(alpha, 0xF4C542));
			graphics.fill(26, -6, 38, 6, a(alpha, 0xF4C542));
			graphics.fill(30, -2, 34, 2, a(alpha, 0x23262B));
			pose.popMatrix();
		}
		pose.popMatrix();

		String title = floor != null ? "CATACOMBS " + floor + " CHEST" : "DUNGEON CHEST";
		graphics.centeredText(font, title, (int) cx, (int) (cy - 70), a(alpha * 0.8F, 0xB0B0B8));

		if (!keyClicked && t >= 700) {
			keyClicked = true;
			play(SoundEvents.LEVER_CLICK, 1.7F, 0.5F);
			play(SoundEvents.VAULT_INSERT_ITEM, 1.0F, 0.6F);
		}
		if (!lidOpened && t >= 850) {
			lidOpened = true;
			play(SoundEvents.IRON_TRAPDOOR_OPEN, 0.7F, 0.6F);
			play(SoundEvents.CHEST_OPEN, 1.2F, 0.4F);
		}
	}

	// ---- Spin --------------------------------------------------------------------------------------------

	private void drawReel(GuiGraphicsExtractor graphics, int width, int height, long t, long stop, float fade) {
		Minecraft client = Minecraft.getInstance();
		Font font = client.font;
		int panelWidth = Math.min(width - 20, STRIDE * 7);
		int panelHeight = CARD_HEIGHT + 12;
		int centerX = width / 2;
		int centerY = (int) (height * 0.58F);
		int left = centerX - panelWidth / 2;
		int top = centerY - panelHeight / 2;

		// Reel position: offset of the winner card's center from the marker, easing to 0
		float winnerTravel = WINNER_INDEX * STRIDE;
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
		float firstCardCenter = centerX - winnerTravel + offset;

		if (spinT >= 0 && spinT < 50 && KittyConfig.get().screenShake) {
			ScreenShake.trigger(0.35F, spinMs / 2);
		}
		playTick(centerX, firstCardCenter, speed);
		if (!landed && t >= stop) {
			landed = true;
			play(SoundEvents.ANVIL_LAND, 1.4F, 0.25F);
			play(SoundEvents.NOTE_BLOCK_BASEDRUM.value(), 0.6F, 0.9F);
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

		graphics.fill(left - 2, top - 14, left + panelWidth + 2, top + panelHeight + 2, 0xE8101014);
		graphics.outline(left - 2, top - 14, panelWidth + 4, panelHeight + 16, 0xFF3A3A44);
		String title = floor != null ? "CATACOMBS " + floor + " CHEST" : "DUNGEON CHEST";
		graphics.centeredText(font, title, centerX, top - 11, 0xFFB0B0B8);
		if (!landed && client.screen != null) {
			graphics.centeredText(font, "Click to skip", centerX, top + panelHeight + 6, 0xFF707078);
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
					play(SoundEvents.NOTE_BLOCK_CHIME.value(), 2F, 0.35F);
				}
			}
			drawCard(graphics, card, Math.round(cardCenter) - CARD_WIDTH / 2, top + 6, landed && i == WINNER_INDEX, t, speed, flash);
		}
		graphics.disableScissor();

		// Edge falloff, standing in for depth of field
		for (int i = 0; i < 34; i++) {
			int alpha = (int) (0xE0 * Math.pow(1F - i / 34F, 1.6));
			graphics.fill(left + i, top, left + i + 1, top + panelHeight, alpha << 24 | 0x101014);
			graphics.fill(left + panelWidth - i - 1, top, left + panelWidth - i, top + panelHeight, alpha << 24 | 0x101014);
		}

		// Center marker
		int marker = 0xFFFFD34D;
		graphics.fill(centerX - 1, top - 2, centerX + 1, top + panelHeight + 2, marker);
		for (int i = 0; i < 4; i++) {
			graphics.fill(centerX - 4 + i, top - 2 + i, centerX + 4 - i, top - 1 + i, marker);
			graphics.fill(centerX - 4 + i, top + panelHeight + 1 - i, centerX + 4 - i, top + panelHeight + 2 - i, marker);
		}
		pose.popMatrix();
	}

	private static void drawCard(GuiGraphicsExtractor graphics, Card card, int x, int y, boolean winner, long t, float speed, float flash) {
		int color = card.color();
		graphics.fill(x, y, x + CARD_WIDTH, y + CARD_HEIGHT, card.gold() ? 0xFF2E2716 : 0xFF24242C);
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
			graphics.outline(x - 1, y - 1, CARD_WIDTH + 2, CARD_HEIGHT + 2, glow << 24 | 0xFFD34D);
			graphics.outline(x, y, CARD_WIDTH, CARD_HEIGHT, glow << 24 | 0xFFD34D);
		}
	}

	/** Ticks each time a card passes the marker, pitched up with the reel's speed. */
	private void playTick(int markerX, float firstCardCenter, float speed) {
		int index = (int) Math.floor((markerX - firstCardCenter + STRIDE / 2F) / STRIDE);
		if (lastTickIndex != -1 && index != lastTickIndex && !landed) {
			play(SoundEvents.UI_BUTTON_CLICK.value(), 1.3F + Math.min(speed / 30F, 0.9F), 0.25F);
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
			play(SoundEvents.TOTEM_USE, 1.3F, 0.5F);
			play(SoundEvents.PLAYER_LEVELUP, 0.8F, 0.7F);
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
		float startY = height * 0.58F;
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
		float scale = Mth.lerp(fly, 2F, winnerGold ? 8F : 6.5F) * (0.85F + 0.15F * fade);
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
		return winnerGold ? GOLD : gradeColor(tier);
	}

	private static int gradeColor(DropTier tier) {
		return switch (tier) {
			case RARE -> BLUE;
			case VERY_RARE -> PURPLE;
			case CRAZY_RARE -> PINK;
			case RNGESUS -> RED;
		};
	}

	private String gradeName() {
		if (winnerGold) {
			return "★ Rare Special Item";
		}
		return switch (tier) {
			case RARE -> "Mil-Spec Grade";
			case VERY_RARE -> "Restricted";
			case CRAZY_RARE -> "Classified";
			case RNGESUS -> "Covert";
		};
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
