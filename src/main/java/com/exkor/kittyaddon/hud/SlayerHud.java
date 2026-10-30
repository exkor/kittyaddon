package com.exkor.kittyaddon.hud;

import java.util.Locale;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.gui.ClientHud;
import com.exkor.kittyaddon.skyblock.Prices;
import com.exkor.kittyaddon.skyblock.SkyBlockState;
import com.exkor.kittyaddon.skyblock.Slayer;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Boss kill timer and slayer RNG meter progress, top left under the info HUD while a slayer quest is active. */
public final class SlayerHud {
	private static final int BAR_WIDTH = 120;

	private SlayerHud() {
	}

	/** Top of the slayer block. */
	public static int top() {
		return 4 + ClientHud.watermarkHeight() + (KittyConfig.get().infoHud ? 24 : 0);
	}

	/** Height this HUD takes, so the overdue HUD can sit below it. */
	public static int height() {
		if (!SkyBlockState.isOnSkyBlock() || Slayer.quest() == null) {
			return 0;
		}
		KittyConfig config = KittyConfig.get();
		int height = 0;
		if (config.bossTimer && timerText() != null) {
			height += 11;
		}
		if (config.rngMeterHud) {
			height += 24;
		}
		return height > 0 ? height + 4 : 0;
	}

	public static void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		if (client.gui.hud.isHidden() || height() == 0) {
			return;
		}
		KittyConfig config = KittyConfig.get();
		Font font = client.font;
		int x = 4;
		int y = top();

		String timer = config.bossTimer ? timerText() : null;
		if (timer != null) {
			graphics.text(font, timer, x, y, Slayer.state() == Slayer.State.BOSS ? 0xFFFF5555 : 0xFF55FF55, true);
			y += 11;
		}
		if (!config.rngMeterHud) {
			return;
		}

		String type = Slayer.typeOf(Slayer.quest());
		Slayer.Meter meter = Slayer.meter(type);
		if (meter.item == null) {
			graphics.text(font, "RNG Meter: no drop selected", x, y, 0xFFFF5FA8, true);
			graphics.text(font, "Pick one at Maddox or open the RNG Meter menu", x, y + 11, 0xFF888888, true);
			return;
		}
		graphics.text(font, "RNG Meter: " + meter.item, x, y, 0xFFFF5FA8, true);
		Long goal = Slayer.goal(type, meter.item);
		if (meter.stored < 0 || goal == null) {
			graphics.text(font, meter.stored < 0 ? "Finish a boss to read the meter" : "Unknown meter goal", x, y + 11, 0xFF888888, true);
			return;
		}

		float progress = Math.min(meter.stored / (float) goal, 1F);
		int barY = y + 12;
		graphics.fill(x, barY, x + BAR_WIDTH, barY + 8, 0xC0141216);
		graphics.fill(x, barY, x + (int) (BAR_WIDTH * progress), barY + 8, 0xFFFF4FA3);
		graphics.outline(x, barY, BAR_WIDTH, 8, 0xFF5A2840);
		String info = String.format(Locale.ROOT, "%.1f%%  %s / %s", progress * 100,
				Prices.formatCoins(meter.stored), Prices.formatCoins(goal));
		if (meter.lastGain > 0 && meter.stored < goal) {
			info += "  ~" + (long) Math.ceil((goal - meter.stored) / (double) meter.lastGain) + " bosses";
		}
		graphics.text(font, info, x + BAR_WIDTH + 5, barY, 0xFFFFFFFF, true);
	}

	private static String timerText() {
		long fight = Slayer.fightMs();
		if (fight >= 0) {
			return "Boss: " + Slayer.formatTime(fight);
		}
		if (Slayer.state() == Slayer.State.SLAIN && Slayer.lastKillMs() >= 0) {
			Long best = Slayer.bestKillMs(Slayer.quest());
			return "Killed in " + Slayer.formatTime(Slayer.lastKillMs())
					+ (best != null ? "  (best " + Slayer.formatTime(best) + ")" : "");
		}
		return null;
	}
}
