package com.exkor.kittyaddon.hud;

import java.util.List;
import java.util.Locale;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.gui.ClientHud;
import com.exkor.kittyaddon.skyblock.OverdueTracker;
import com.exkor.kittyaddon.skyblock.SkyBlockState;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Overdue tracker for what you're doing right now (slayer quest, dungeon floor, Kuudra tier, Garden): the rarest
 * drops with attempts since your last one against the odds, colored green while on track, yellow past the odds,
 * red at twice the odds.
 */
public final class OverdueHud {
	private static final int ROWS = 5;

	private OverdueHud() {
	}

	public static void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		KittyConfig config = KittyConfig.get();
		if (!config.overdueHud || !SkyBlockState.isOnSkyBlock() || client.options.hideGui) {
			return;
		}
		OverdueTracker.Activity activity = OverdueTracker.currentActivity();
		if (activity == null) {
			return;
		}
		List<OverdueTracker.Row> rows = OverdueTracker.rows(activity, ROWS);
		if (rows.isEmpty()) {
			return;
		}

		int x = 4;
		int y = 4 + ClientHud.watermarkHeight() + (config.infoHud ? 24 : 0);
		graphics.text(client.font, "Overdue: " + OverdueTracker.activityName(activity), x, y, 0xFFFF5FA8, true);
		y += 11;
		for (OverdueTracker.Row row : rows) {
			String count;
			int color;
			if (row.expected() != null) {
				double ratio = row.ratio();
				count = String.format(Locale.ROOT, "%,d / %,d (%.2fx)", row.attempts(), Math.round(row.expected()), ratio);
				color = ratio >= 2 ? 0xFFFF5555 : ratio >= 1 ? 0xFFFFFF55 : 0xFF55FF55;
			} else {
				count = String.format(Locale.ROOT, "%,d runs", row.attempts());
				color = 0xFFAAAAAA;
			}
			graphics.text(client.font, row.item(), x, y, 0xFFFFFFFF, true);
			graphics.text(client.font, count, x + client.font.width(row.item()) + 6, y, color, true);
			y += 10;
		}
	}
}
