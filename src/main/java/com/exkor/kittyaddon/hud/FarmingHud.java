package com.exkor.kittyaddon.hud;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.skyblock.FarmingTracker;
import com.exkor.kittyaddon.skyblock.Garden;
import com.exkor.kittyaddon.skyblock.JacobContests;
import com.exkor.kittyaddon.skyblock.Pests;
import com.exkor.kittyaddon.skyblock.Prices;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2fStack;

/**
 * The Garden HUD on the left: farming rates for this session, pests alive and where, and Jacob's contest (the
 * next one with its crops, or your progress against the medal brackets during one). Plus an arrow above the
 * hotbar pointing at the nearest pest.
 */
public final class FarmingHud {
	private static final int PINK = 0xFFFF5FA8;
	private static final int LABEL = 0xFFAAAAAA;
	private static final int VALUE = 0xFFFFFFFF;

	private FarmingHud() {
	}

	public static void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		if (client.gui.hud.isHidden() || client.player == null || !Garden.inGarden()) {
			return;
		}
		KittyConfig config = KittyConfig.get();
		Font font = client.font;
		int x = 4;
		int y = graphics.guiHeight() / 2 - 40;

		if (config.farmingHud && FarmingTracker.hasSession()) {
			Garden.Crop crop = FarmingTracker.crop();
			graphics.text(font, "Farming" + (crop != null ? ": " + crop.label : ""), x, y, PINK, true);
			y += 11;
			y = row(graphics, font, x, y, "Crops/h", Prices.formatCoins(FarmingTracker.cropsPerHour()), VALUE);
			y = row(graphics, font, x, y, "Blocks/s", String.format(Locale.ROOT, "%.1f", FarmingTracker.blocksPerSecond()), VALUE);
			y = row(graphics, font, x, y, "Coins/h", Prices.formatCoins(FarmingTracker.coinsPerHour()), 0xFFFFAA00);
			if (FarmingTracker.xpPerHour() > 0) {
				y = row(graphics, font, x, y, "XP/h", Prices.formatCoins(FarmingTracker.xpPerHour()), 0xFF55FFFF);
			}
			y = row(graphics, font, x, y, "Session", time(FarmingTracker.activeMs()) + (FarmingTracker.isPaused() ? " (paused)" : ""),
					FarmingTracker.isPaused() ? LABEL : VALUE);
			y += 4;
		}

		if (config.pestHelper && Pests.alive() >= 0) {
			int count = Pests.alive();
			String text = count == 0 ? "No pests" : count + (count == 1 ? " pest" : " pests") + (Pests.plots() != null ? " in " + Pests.plots() : "");
			graphics.text(font, text, x, y, count == 0 ? 0xFF55FF55 : count >= 4 ? 0xFFFF5555 : 0xFFFFFF55, true);
			y += 15;
		}

		if (config.contestTracker) {
			renderContest(graphics, font, x, y, config);
		}
		if (config.pestHelper && config.pestArrow) {
			renderPestArrow(graphics, font, client);
		}
	}

	private static int row(GuiGraphicsExtractor graphics, Font font, int x, int y, String label, String value, int color) {
		graphics.text(font, label, x, y, LABEL, true);
		graphics.text(font, value, x + 52, y, color, true);
		return y + 10;
	}

	private static void renderContest(GuiGraphicsExtractor graphics, Font font, int x, int y, KittyConfig config) {
		Garden.Crop active = JacobContests.activeCrop();
		if (active != null) {
			graphics.text(font, "Contest: " + active.label + (JacobContests.timeLeft() != null ? " " + JacobContests.timeLeft() : ""), x, y, 0xFFFFC233, true);
			y += 11;
			long collected = JacobContests.collected();
			if (collected >= 0) {
				y = row(graphics, font, x, y, "Collected", String.format(Locale.ROOT, "%,d", collected), VALUE);
			}
			Map<JacobContests.Medal, Long> brackets = JacobContests.brackets(active);
			for (JacobContests.Medal medal : JacobContests.Medal.values()) {
				Long need = brackets.get(medal);
				if (need == null) {
					continue;
				}
				boolean reached = collected >= need;
				String name = medal.name().charAt(0) + medal.name().substring(1).toLowerCase(Locale.ROOT);
				String value = reached ? "✔" : collected >= 0 ? Prices.formatCoins(need - collected) + " to go" : Prices.formatCoins(need);
				graphics.text(font, name, x + 4, y, 0xFF000000 | medal.color, true);
				graphics.text(font, value, x + 56, y, reached ? 0xFF55FF55 : LABEL, true);
				y += 10;
			}
			return;
		}
		Map.Entry<Long, List<Garden.Crop>> next = JacobContests.next();
		if (next == null) {
			return;
		}
		long until = next.getKey() - System.currentTimeMillis();
		Garden.Crop farming = FarmingTracker.crop();
		String crops = next.getValue().stream()
				.map(c -> c == farming ? "★" + c.label : c.label)
				.collect(Collectors.joining(", "));
		graphics.text(font, "Next contest in " + time(until), x, y, 0xFFFFC233, true);
		graphics.text(font, crops, x, y + 10, next.getValue().contains(farming) ? 0xFF55FF55 : LABEL, true);
	}

	/** An arrow above the hotbar turning toward the nearest pest, with its distance. */
	private static void renderPestArrow(GuiGraphicsExtractor graphics, Font font, Minecraft client) {
		Vec3 pest = Pests.nearest();
		if (pest == null) {
			return;
		}
		Vec3 to = pest.subtract(client.player.position());
		double distance = to.length();
		if (distance < 3) {
			return;
		}
		float angle = (float) Math.toDegrees(Math.atan2(-to.x, to.z)) - client.player.getYRot();
		int cx = graphics.guiWidth() / 2;
		int cy = graphics.guiHeight() - 62;
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(cx, cy);
		pose.rotate((float) Math.toRadians(Mth.wrapDegrees(angle)));
		int color = 0xFF000000 | Pests.COLOR;
		// Arrow pointing up (straight ahead), drawn as a stack of rows
		for (int row = 0; row < 9; row++) {
			graphics.fill(-row, -10 + row, row + 1, -9 + row, color);
		}
		graphics.fill(-2, -1, 3, 8, color);
		pose.popMatrix();
		graphics.centeredText(font, String.format(Locale.ROOT, "Pest %.0fm", distance), cx, cy + 11, color);
	}

	private static String time(long ms) {
		Duration d = Duration.ofMillis(Math.max(ms, 0));
		long hours = d.toHours();
		return hours > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", hours, d.toMinutesPart(), d.toSecondsPart())
				: String.format(Locale.ROOT, "%d:%02d", d.toMinutesPart(), d.toSecondsPart());
	}
}
