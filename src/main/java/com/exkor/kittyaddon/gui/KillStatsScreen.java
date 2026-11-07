package com.exkor.kittyaddon.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.exkor.kittyaddon.skyblock.Slayer;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.joml.Matrix3x2fStack;

/**
 * Slayer kill times per tier: kills, best, average and last, plus a bar graph of recent kills for the selected tier
 * (green under your average, pink over, gold for your best) so you can see if your setup is getting faster.
 */
public class KillStatsScreen extends Screen {
	private static final List<String> TIERS = List.of("I", "II", "III", "IV", "V");
	// Accent colors follow the settings menu's UI Customization
	private static int pink() { return com.exkor.kittyaddon.menu.ScreenTheme.accentRgb(); }
	private static int pinkPale() { return com.exkor.kittyaddon.menu.ScreenTheme.accentPaleRgb(); }
	private static final int ROW = 16;
	private static final int GRAPH_KILLS = 40;

	private String type;
	private String selected;

	public KillStatsScreen() {
		super(Component.literal("Kill Times"));
		type = Slayer.quest() != null ? Slayer.typeOf(Slayer.quest()) : Slayer.TYPES.getFirst();
		pickDefaultTier();
	}

	/** The current quest's tier, else the highest tier with kills. */
	private void pickDefaultTier() {
		selected = null;
		if (Slayer.quest() != null && Slayer.typeOf(Slayer.quest()).equals(type)) {
			selected = Slayer.quest();
			return;
		}
		for (String tier : TIERS) {
			if (!Slayer.killHistory(type + " " + tier).isEmpty()) {
				selected = type + " " + tier;
			}
		}
	}

	@Override
	protected void init() {
		int buttonWidth = Math.min(110, (width - 20) / Slayer.TYPES.size() - 4);
		int left = (width - Slayer.TYPES.size() * (buttonWidth + 4) + 4) / 2;
		for (int i = 0; i < Slayer.TYPES.size(); i++) {
			String slayer = Slayer.TYPES.get(i);
			addRenderableWidget(Button.builder(Component.literal(slayer.substring(0, slayer.indexOf(' '))), b -> {
				type = slayer;
				pickDefaultTier();
			}).bounds(left + i * (buttonWidth + 4), 30, buttonWidth, 18).build());
		}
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
		graphics.centeredText(font, Component.literal(type.toUpperCase(Locale.ROOT) + " KILL TIMES").withStyle(ChatFormatting.BOLD),
				0, 0, 0xFF000000 | pink());
		pose.popMatrix();

		// Table: one row per tier
		int tableWidth = 340;
		int left = width / 2 - tableWidth / 2;
		int y = 58;
		String[] headers = {"Tier", "Kills", "Best", "Average", "Last"};
		int[] columns = {0, 60, 120, 200, 280};
		for (int i = 0; i < headers.length; i++) {
			graphics.text(font, headers[i], left + columns[i], y, 0xFF000000 | pinkPale(), true);
		}
		graphics.fill(left, y + 11, left + tableWidth, y + 12, 0xFF000000 | pink());
		y += 16;
		for (String tier : TIERS) {
			String boss = type + " " + tier;
			List<Long> history = Slayer.killHistory(boss);
			boolean isSelected = boss.equals(selected);
			if (isSelected) {
				graphics.fill(left - 4, y - 3, left + tableWidth, y + ROW - 5, 0x40FF4FA3);
			} else if (mouseX >= left && mouseX < left + tableWidth && mouseY >= y - 3 && mouseY < y + ROW - 5) {
				graphics.fill(left - 4, y - 3, left + tableWidth, y + ROW - 5, 0x18FFFFFF);
			}
			int color = history.isEmpty() ? 0xFF6A6A6A : 0xFFFFFFFF;
			graphics.text(font, "Tier " + tier, left + columns[0], y, color, true);
			graphics.text(font, String.valueOf(history.size()), left + columns[1], y, color, true);
			if (!history.isEmpty()) {
				Long best = Slayer.bestKillMs(boss);
				graphics.text(font, best != null ? Slayer.formatTime(best) : "-", left + columns[2], y, 0xFFFFC233, true);
				graphics.text(font, Slayer.formatTime(average(history)), left + columns[3], y, color, true);
				graphics.text(font, Slayer.formatTime(history.getLast()), left + columns[4], y, color, true);
			} else {
				graphics.text(font, "-", left + columns[2], y, color, true);
			}
			y += ROW;
		}

		drawGraph(graphics, left, y + 14, tableWidth);
	}

	/** Bars for the selected tier's recent kills, newest on the right, with the average as a dashed line. */
	private void drawGraph(GuiGraphicsExtractor graphics, int left, int top, int graphWidth) {
		if (selected == null) {
			graphics.centeredText(font, "No kills recorded yet. Times are recorded on SkyBlock.", width / 2, top + 20, com.exkor.kittyaddon.menu.ScreenTheme.SUBTEXT_COLOR);
			return;
		}
		List<Long> history = Slayer.killHistory(selected);
		graphics.text(font, "Recent kills: " + selected, left, top, 0xFF000000 | pinkPale(), true);
		int graphTop = top + 14;
		int graphHeight = Math.max(40, height - graphTop - 16);
		graphics.fill(left, graphTop, left + graphWidth, graphTop + graphHeight, (0x80000000 | com.exkor.kittyaddon.menu.ScreenTheme.cardBgRgb()));
		graphics.outline(left, graphTop, graphWidth, graphHeight, com.exkor.kittyaddon.menu.ScreenTheme.TRACK);
		if (history.isEmpty()) {
			graphics.centeredText(font, "No kills for this tier yet", left + graphWidth / 2, graphTop + graphHeight / 2 - 4, com.exkor.kittyaddon.menu.ScreenTheme.SUBTEXT_COLOR);
			return;
		}

		List<Long> recent = new ArrayList<>(history.subList(Math.max(0, history.size() - GRAPH_KILLS), history.size()));
		long max = recent.stream().mapToLong(Long::longValue).max().orElse(1);
		long average = average(history);
		Long best = Slayer.bestKillMs(selected);
		int barSlot = (graphWidth - 8) / GRAPH_KILLS;
		int barWidth = Math.max(2, barSlot - 2);
		int x = left + graphWidth - 4 - recent.size() * barSlot;
		for (long time : recent) {
			int barHeight = Math.max(2, (int) ((graphHeight - 8) * (time / (double) max)));
			int color = best != null && time == best ? 0xFFFFC233 : time <= average ? 0xFF3BD16F : 0xFF000000 | pink();
			graphics.fill(x, graphTop + graphHeight - 4 - barHeight, x + barWidth, graphTop + graphHeight - 4, color);
			x += barSlot;
		}
		int averageY = graphTop + graphHeight - 4 - (int) ((graphHeight - 8) * (average / (double) max));
		for (int dash = left + 4; dash < left + graphWidth - 4; dash += 6) {
			graphics.fill(dash, averageY, dash + 3, averageY + 1, 0xC0FFFFFF);
		}
		graphics.text(font, "avg " + Slayer.formatTime(average), left + 6, averageY - 10, 0xFFDDDDDD, true);
	}

	private static long average(List<Long> times) {
		return (long) times.stream().mapToLong(Long::longValue).average().orElse(0);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		// Click a tier row to graph it
		int tableWidth = 340;
		int left = width / 2 - tableWidth / 2;
		int y = 58 + 16;
		for (String tier : TIERS) {
			if (event.x() >= left && event.x() < left + tableWidth && event.y() >= y - 3 && event.y() < y + ROW - 5) {
				selected = type + " " + tier;
				return true;
			}
			y += ROW;
		}
		return super.mouseClicked(event, doubleClick);
	}
}
