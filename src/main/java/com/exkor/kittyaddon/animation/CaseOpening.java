package com.exkor.kittyaddon.animation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.skyblock.DropChances;
import com.exkor.kittyaddon.skyblock.DungeonLoot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;

/**
 * CS:GO style case opening for dungeon chest rewards: a reel of the floor's loot spins past a marker, slows
 * down and lands on the item actually received, then the regular drop animation plays.
 */
public final class CaseOpening {
	private static final int CARDS = 50;
	private static final int WINNER_INDEX = 42;
	private static final int CARD_WIDTH = 50;
	private static final int CARD_HEIGHT = 58;
	private static final int STRIDE = CARD_WIDTH + 4;
	private static final long SETTLE_MS = 300;
	private static final long HOLD_MS = 2200;
	private static final long CLOSE_MS = 350;
	private static final int MAX_QUEUED = 3;

	private static final Deque<CaseOpening> queue = new ArrayDeque<>();
	private static CaseOpening current;

	private final String floor;
	private final String winnerName;
	private final DropTier tier;
	private final int itemColor;
	private final String subtitle;
	private final String priceId;
	private final List<Card> cards = new ArrayList<>();
	/** Where in the winning card the reel stops before snapping to center, like CS:GO's off-center landings. */
	private final float landingJitter;
	private final long spinMs = (long) (KittyConfig.get().spinSeconds * 1000);
	private long startMs;
	private int lastTickIndex = -1;
	private boolean landed;

	private record Card(ItemStack stack, int color) {
	}

	private CaseOpening(String floor, String winnerName, DropTier tier, int itemColor, String subtitle, String priceId) {
		this.floor = floor;
		this.winnerName = winnerName;
		this.tier = tier;
		this.itemColor = itemColor;
		this.subtitle = subtitle;
		this.priceId = priceId;
		this.landingJitter = (ThreadLocalRandom.current().nextFloat() - 0.5F) * CARD_WIDTH * 0.8F;
	}

	/** Queues a case opening that lands on {@code item}. */
	public static CaseOpening open(String floor, String item, DropTier tier, int itemColor, String subtitle, String priceId) {
		if (queue.size() >= MAX_QUEUED) {
			queue.pollFirst();
		}
		CaseOpening opening = new CaseOpening(floor, item, tier, itemColor, subtitle, priceId);
		queue.addLast(opening);
		return opening;
	}

	public boolean hasLanded() {
		return landed;
	}

	/** Jumps straight to the landing if the reel is spinning. */
	public void skip() {
		long elapsed = Util.getMillis() - startMs;
		if (startMs != 0 && !landed && elapsed < spinMs + SETTLE_MS) {
			startMs = Util.getMillis() - spinMs - SETTLE_MS;
			lastTickIndex = -1;
		}
	}

	public static void render(GuiGraphicsExtractor graphics) {
		if (current == null || current.isFinished()) {
			current = queue.pollFirst();
			if (current == null) {
				return;
			}
			current.start();
		}
		current.draw(graphics);
	}

	private void start() {
		startMs = Util.getMillis();
		ThreadLocalRandom random = ThreadLocalRandom.current();

		// Weight fillers by 1 / meter score so cheap loot is common and Necron's Handle is a tease
		Map<String, Long> pool = DungeonLoot.pool(floor, winnerName);
		List<String> names = new ArrayList<>(pool.keySet());
		double[] weights = names.stream().mapToDouble(name -> 1.0 / Math.max(pool.get(name), 1)).toArray();
		double total = 0;
		for (double weight : weights) {
			total += weight;
		}

		for (int i = 0; i < CARDS; i++) {
			if (i == WINNER_INDEX || names.isEmpty()) {
				cards.add(new Card(DropChances.createStack(winnerName), cardColor(tier)));
				continue;
			}
			double roll = random.nextDouble() * total;
			int pick = 0;
			while (pick < names.size() - 1 && (roll -= weights[pick]) > 0) {
				pick++;
			}
			String name = names.get(pick);
			cards.add(new Card(DropChances.createStack(name), cardColor(DropTier.fromMeterScore(pool.get(name)))));
		}
	}

	private boolean isFinished() {
		return Util.getMillis() - startMs > spinMs + SETTLE_MS + HOLD_MS + CLOSE_MS;
	}

	private void draw(GuiGraphicsExtractor graphics) {
		long t = Util.getMillis() - startMs;
		Minecraft client = Minecraft.getInstance();
		Font font = client.font;

		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		int panelWidth = Math.min(width - 20, STRIDE * 7);
		int panelHeight = CARD_HEIGHT + 12;
		int centerX = width / 2;
		int centerY = (int) (height * 0.64F);
		int left = centerX - panelWidth / 2;
		int top = centerY - panelHeight / 2;

		// Reel position: offset of the winner card's center from the marker, easing to 0
		float winnerTravel = WINNER_INDEX * STRIDE;
		float offset;
		if (t < spinMs) {
			float p = t / (float) spinMs;
			offset = (winnerTravel + landingJitter) * (1F - easeOutQuint(p)) - landingJitter;
		} else {
			float p = Math.min((t - spinMs) / (float) SETTLE_MS, 1F);
			offset = -landingJitter * (1F - easeOutCubic(p));
		}
		// x of card i's center = marker + (i - WINNER_INDEX) * STRIDE + offset
		float firstCardCenter = centerX - winnerTravel + offset;

		playTick(centerX, firstCardCenter);
		if (!landed && t >= spinMs + SETTLE_MS) {
			landed = true;
			DropAnimations.play(tier, winnerName, itemColor, subtitle, priceId);
		}

		float open = t > spinMs + SETTLE_MS + HOLD_MS
				? 1F - Math.min((t - spinMs - SETTLE_MS - HOLD_MS) / (float) CLOSE_MS, 1F)
				: Math.min(t / 200F, 1F);
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(centerX, centerY);
		pose.scale(1F, easeOutCubic(open));
		pose.translate(-centerX, -centerY);

		graphics.fill(left - 2, top - 14, left + panelWidth + 2, top + panelHeight + 2, 0xE0101014);
		graphics.outline(left - 2, top - 14, panelWidth + 4, panelHeight + 16, 0xFF3A3A44);
		String title = floor != null ? "CATACOMBS " + floor + " CHEST" : "DUNGEON CHEST";
		graphics.centeredText(font, title, centerX, top - 11, 0xFFB0B0B8);
		if (!landed && client.screen != null) {
			graphics.centeredText(font, "Click to skip", centerX, top + panelHeight + 6, 0xFF707078);
		}

		graphics.enableScissor(left, top, left + panelWidth, top + panelHeight);
		for (int i = 0; i < cards.size(); i++) {
			int cardCenter = Math.round(firstCardCenter + i * STRIDE);
			if (cardCenter + CARD_WIDTH < left || cardCenter - CARD_WIDTH > left + panelWidth) {
				continue;
			}
			drawCard(graphics, cards.get(i), cardCenter - CARD_WIDTH / 2, top + 6, landed && i == WINNER_INDEX, t);
		}
		graphics.disableScissor();

		// Edge shading so cards fade in and out of the window
		for (int i = 0; i < 24; i++) {
			int alpha = (int) (0xC0 * (1F - i / 24F));
			graphics.fill(left + i, top, left + i + 1, top + panelHeight, alpha << 24 | 0x101014);
			graphics.fill(left + panelWidth - i - 1, top, left + panelWidth - i, top + panelHeight, alpha << 24 | 0x101014);
		}

		// Center marker
		graphics.fill(centerX - 1, top - 2, centerX + 1, top + panelHeight + 2, 0xFFFFD34D);
		for (int i = 0; i < 4; i++) {
			graphics.fill(centerX - 4 + i, top - 2 + i, centerX + 4 - i, top - 1 + i, 0xFFFFD34D);
			graphics.fill(centerX - 4 + i, top + panelHeight + 1 - i, centerX + 4 - i, top + panelHeight + 2 - i, 0xFFFFD34D);
		}
		pose.popMatrix();
	}

	private static void drawCard(GuiGraphicsExtractor graphics, Card card, int x, int y, boolean winner, long t) {
		graphics.fill(x, y, x + CARD_WIDTH, y + CARD_HEIGHT, 0xFF24242C);
		graphics.fillGradient(x, y + CARD_HEIGHT / 2, x + CARD_WIDTH, y + CARD_HEIGHT, 0x00000000, 0x55000000 | card.color() & 0xFFFFFF);
		graphics.fill(x, y + CARD_HEIGHT - 3, x + CARD_WIDTH, y + CARD_HEIGHT, 0xFF000000 | card.color());

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x + CARD_WIDTH / 2F - 16, y + CARD_HEIGHT / 2F - 18);
		pose.scale(2F, 2F);
		graphics.item(card.stack(), 0, 0);
		pose.popMatrix();

		if (winner) {
			int glow = (int) (0x80 + 0x7F * (0.5F + 0.5F * Mth.sin(t / 120F)));
			graphics.outline(x - 1, y - 1, CARD_WIDTH + 2, CARD_HEIGHT + 2, glow << 24 | 0xFFD34D);
			graphics.outline(x, y, CARD_WIDTH, CARD_HEIGHT, glow << 24 | 0xFFD34D);
		}
	}

	/** Clicks each time a card edge passes the marker, which naturally slows down with the reel. */
	private void playTick(int markerX, float firstCardCenter) {
		int index = (int) Math.floor((markerX - firstCardCenter + STRIDE / 2F) / STRIDE);
		if (lastTickIndex != -1 && index != lastTickIndex && !landed && KittyConfig.get().sounds) {
			Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.8F, 0.25F));
		}
		lastTickIndex = index;
	}

	/** CS:GO grade colors: blue, purple, pink, red. */
	private static int cardColor(DropTier tier) {
		return switch (tier) {
			case RARE -> 0x4B69FF;
			case VERY_RARE -> 0x8847FF;
			case CRAZY_RARE -> 0xD32CE6;
			case RNGESUS -> 0xEB4B4B;
		};
	}

	private static float easeOutQuint(float x) {
		float inv = 1F - x;
		return 1F - inv * inv * inv * inv * inv;
	}

	private static float easeOutCubic(float x) {
		float inv = 1F - x;
		return 1F - inv * inv * inv;
	}
}
