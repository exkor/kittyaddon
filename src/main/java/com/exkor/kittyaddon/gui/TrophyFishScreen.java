package com.exkor.kittyaddon.gui;

import java.util.List;

import com.exkor.kittyaddon.skyblock.TrophyFish;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.joml.Matrix3x2fStack;

/**
 * Trophy fish collection: a row per fish with each tier's icon and count (dimmed until caught), and bars
 * toward Hypixel's Gold (100 catches) and Diamond (600) pity for that fish.
 */
public class TrophyFishScreen extends Screen {
	private static final int TOP = 64;
	private static final int ROW = 24;
	// Accent colors follow the settings menu's UI Customization
	private static int pink() { return com.exkor.kittyaddon.menu.ScreenTheme.accentRgb(); }
	private static int pinkPale() { return com.exkor.kittyaddon.menu.ScreenTheme.accentPaleRgb(); }
	private static final int[] TIER_COLORS = {0xFF8A6A4A, 0xFFC0C0C0, 0xFFFFAA00, 0xFF55FFFF};

	private double scroll;

	public TrophyFishScreen() {
		super(Component.literal("Trophy Fish"));
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		graphics.fillGradient(0, 0, width, height, com.exkor.kittyaddon.menu.ScreenTheme.backdropTop(), com.exkor.kittyaddon.menu.ScreenTheme.backdropBottom());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(width / 2F, 8);
		pose.scale(1.6F, 1.6F);
		graphics.centeredText(font, Component.literal("TROPHY FISH").withStyle(ChatFormatting.BOLD), 0, 0, 0xFF000000 | pink());
		pose.popMatrix();

		List<String> fish = TrophyFish.names();
		int have = 0;
		for (String name : fish) {
			for (String tier : TrophyFish.TIERS) {
				have += TrophyFish.count(name, tier) > 0 ? 1 : 0;
			}
		}
		int total = fish.size() * TrophyFish.TIERS.size();
		int barWidth = 200;
		int barX = width / 2 - barWidth / 2;
		graphics.fill(barX, 30, barX + barWidth, 38, (0xC0000000 | com.exkor.kittyaddon.menu.ScreenTheme.cardBgRgb()));
		graphics.fill(barX, 30, barX + (int) (barWidth * (total == 0 ? 0 : have / (double) total)), 38, 0xFF000000 | pink());
		graphics.outline(barX, 30, barWidth, 8, com.exkor.kittyaddon.menu.ScreenTheme.TRACK);
		graphics.text(font, have + " / " + total + " tiers caught", barX + barWidth + 6, 30, 0xFF000000 | pinkPale(), true);
		graphics.fill(0, TOP - 6, width, TOP - 5, 0xFF000000 | pink());

		int tableWidth = Math.min(width - 20, 420);
		int left = (width - tableWidth) / 2;
		int nameWidth = fish.stream().mapToInt(font::width).max().orElse(100);
		int iconsX = left + nameWidth + 10;
		int pityX = iconsX + 4 * 34 + 8;
		int pityWidth = Math.max(40, (left + tableWidth - pityX - 6) / 2);
		double maxScroll = Math.max(0, fish.size() * ROW + 8 - (height - TOP));
		scroll = Mth.clamp(scroll, 0, maxScroll);

		graphics.enableScissor(0, TOP, width, height);
		for (int i = 0; i < fish.size(); i++) {
			String name = fish.get(i);
			int y = TOP + 4 + i * ROW - (int) scroll;
			if (y + ROW < TOP || y > height) {
				continue;
			}
			if (i % 2 == 0) {
				graphics.fill(left - 4, y - 3, left + tableWidth, y + ROW - 3, 0x20FFFFFF);
			}
			graphics.text(font, name, left, y + 5, 0xFFFFFFFF, true);
			for (int t = 0; t < TrophyFish.TIERS.size(); t++) {
				String tier = TrophyFish.TIERS.get(t);
				int count = TrophyFish.count(name, tier);
				int x = iconsX + t * 34;
				graphics.item(TrophyFish.icon(name, tier), x, y);
				if (count == 0) {
					graphics.fill(x, y, x + 16, y + 16, 0xB0000000);
				}
				graphics.text(font, count > 999 ? "999+" : String.valueOf(count), x + 18, y + 5,
						count > 0 ? TIER_COLORS[t] : 0xFF555555, true);
			}
			drawPity(graphics, pityX, y + 2, pityWidth, TrophyFish.sinceGold(name), TrophyFish.GOLD_PITY, TIER_COLORS[2]);
			drawPity(graphics, pityX + pityWidth + 6, y + 2, pityWidth, TrophyFish.sinceDiamond(name), TrophyFish.DIAMOND_PITY, TIER_COLORS[3]);
		}
		graphics.disableScissor();
		graphics.text(font, "Gold pity", pityX, TOP - 16, 0xFFFFAA00, true);
		graphics.text(font, "Diamond pity", pityX + pityWidth + 6, TOP - 16, 0xFF55FFFF, true);
	}

	/** Catches since the last Gold or Diamond of this fish against the pity limit. */
	private void drawPity(GuiGraphicsExtractor graphics, int x, int y, int barWidth, int since, int pity, int color) {
		float progress = Math.min(since / (float) pity, 1F);
		graphics.fill(x, y + 9, x + barWidth, y + 13, (0xC0000000 | com.exkor.kittyaddon.menu.ScreenTheme.cardBgRgb()));
		graphics.fill(x, y + 9, x + (int) (barWidth * progress), y + 13, color);
		String text = since + "/" + pity;
		graphics.text(font, text, x, y - 1, progress >= 0.8F ? color : 0xFFAAAAAA, true);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		scroll -= scrollY * 24;
		return true;
	}
}
