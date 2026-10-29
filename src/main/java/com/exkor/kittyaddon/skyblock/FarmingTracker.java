package com.exkor.kittyaddon.skyblock;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Util;

/**
 * Farming session stats for the HUD: crops per hour (from your tool's Cultivating counter, so fortune counts),
 * blocks broken per second, coins per hour at the best of NPC or bazaar price, and Farming XP per hour from the
 * action bar. The session timer only runs while you're farming and pauses after 30 seconds idle.
 */
public final class FarmingTracker {
	/** Action bar skill XP: "+12.5 Farming (1,234.5/5,000)" or "+12.5 Farming (45.2%)". */
	private static final Pattern FARMING_XP = Pattern.compile("\\+([\\d,.]+) Farming \\(([\\d,.]+)(/|%)");
	private static final long IDLE_MS = 30_000;
	private static final long BPS_WINDOW_MS = 3_000;

	private static Garden.Crop crop;
	private static long lastCounter = -1;
	private static String lastTool;
	private static long crops;
	private static double coins;
	private static double xp;
	private static double lastProgress = -1;
	private static String lastXpText;
	private static long activeMs;
	// Far in the past: the game clock starts near 0, so 0 would count as "just farmed" right after launch
	private static long lastActivity = -IDLE_MS * 10;
	private static long lastTick = Util.getMillis();
	private static final Deque<Long> breaks = new ArrayDeque<>();

	private FarmingTracker() {
	}

	public static void register() {
		ClientPlayerBlockBreakEvents.AFTER.register((level, player, pos, state) -> {
			if (!Garden.inGarden()) {
				return;
			}
			Garden.Crop broken = Garden.Crop.byBlock(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath());
			if (broken != null) {
				crop = broken;
				breaks.addLast(Util.getMillis());
				lastActivity = Util.getMillis();
			}
		});
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (!overlay || !Garden.inGarden()) {
				return;
			}
			String text = SkyBlockState.clean(message.getString());
			Matcher m = FARMING_XP.matcher(text);
			if (!m.find()) {
				return;
			}
			try {
				double gain = Double.parseDouble(m.group(1).replace(",", ""));
				double progress = Double.parseDouble(m.group(2).replace(",", ""));
				// The action bar is resent every second with the same text, so count changes, not messages
				if (m.group(3).equals("/")) {
					if (lastProgress >= 0 && progress > lastProgress) {
						xp += progress - lastProgress;
					} else if (lastProgress >= 0 && progress < lastProgress) {
						// Levelled up: progress starts over
						xp += gain;
					}
					lastProgress = progress;
				} else if (!text.equals(lastXpText)) {
					xp += gain;
				}
				lastXpText = text;
			} catch (NumberFormatException ignored) {
			}
		});
	}

	/** Called every client tick. */
	public static void tick() {
		long now = Util.getMillis();
		long dt = now - lastTick;
		lastTick = now;
		Minecraft client = Minecraft.getInstance();
		if (client.player == null || !Garden.inGarden()) {
			return;
		}
		// The held tool's counter goes up by every crop it farms
		var held = client.player.getMainHandItem();
		String tool = ItemValue.id(held);
		long counter = Garden.toolCounter(held);
		Garden.Crop toolCrop = Garden.Crop.byTool(tool);
		if (counter >= 0 && tool != null && tool.equals(lastTool) && lastCounter >= 0 && counter > lastCounter) {
			long gained = counter - lastCounter;
			Garden.Crop counted = toolCrop != null ? toolCrop : crop;
			if (counted != null) {
				crop = counted;
				crops += gained;
				coins += gained * counted.price();
				lastActivity = now;
			}
		}
		lastTool = tool;
		lastCounter = counter;

		while (!breaks.isEmpty() && now - breaks.peekFirst() > BPS_WINDOW_MS) {
			breaks.pollFirst();
		}
		if (now - lastActivity < IDLE_MS) {
			activeMs += dt;
		}
	}

	public static void reset() {
		crops = 0;
		coins = 0;
		xp = 0;
		activeMs = 0;
		breaks.clear();
	}

	public static boolean hasSession() {
		return activeMs > 0;
	}

	public static boolean isPaused() {
		return Util.getMillis() - lastActivity >= IDLE_MS;
	}

	public static Garden.Crop crop() {
		return crop;
	}

	public static long activeMs() {
		return activeMs;
	}

	private static double perHour(double amount) {
		return activeMs < 5_000 ? 0 : amount / (activeMs / 3_600_000.0);
	}

	public static double cropsPerHour() {
		return perHour(crops);
	}

	public static double coinsPerHour() {
		return perHour(coins);
	}

	public static double xpPerHour() {
		return perHour(xp);
	}

	public static long crops() {
		return crops;
	}

	public static double coins() {
		return coins;
	}

	public static double blocksPerSecond() {
		return breaks.size() / (BPS_WINDOW_MS / 1000.0);
	}
}
