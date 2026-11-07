package com.exkor.kittyaddon.gui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import com.exkor.kittyaddon.animation.DropTier;
import com.exkor.kittyaddon.animation.Grades;
import com.exkor.kittyaddon.skyblock.DropChances;
import com.exkor.kittyaddon.skyblock.DropLog;
import com.exkor.kittyaddon.skyblock.Prices;
import com.exkor.kittyaddon.skyblock.RareDropTracker;
import com.exkor.kittyaddon.skyblock.Slayer;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;

/**
 * Bestiary-style collection per slayer: every rare drop (under 10% odds, the ones Hypixel announces) as a card,
 * checked off with a StatTrak count once it's in your drop log, dimmed with a "?" until then.
 */
public class SlayerCollectionScreen extends Screen {
	private static final int CARD_WIDTH = 56;
	private static final int CARD_HEIGHT = 68;
	private static final int GAP = 6;
	private static final int TOP = 74;
	// Accent colors follow the settings menu's UI Customization
	private static int pink() { return com.exkor.kittyaddon.menu.ScreenTheme.accentRgb(); }
	private static int pinkPale() { return com.exkor.kittyaddon.menu.ScreenTheme.accentPaleRgb(); }
	private static final double MAX_CHANCE = 10;

	/** @param odds tier name to chance, e.g. "V" to 0.0136 */
	private record Drop(String item, ItemStack icon, DropTier tier, boolean gold, double bestChance,
			Map<String, Double> odds, Long meterGoal, int count) {
	}

	private final List<String> logged;
	private String type;
	private List<Drop> drops = List.of();
	private double scroll;

	public SlayerCollectionScreen() {
		super(Component.literal("Slayer Collection"));
		logged = DropLog.read().stream().map(DropLog.Entry::item).toList();
		type = Slayer.quest() != null ? Slayer.typeOf(Slayer.quest()) : Slayer.TYPES.getFirst();
		load();
	}

	private void load() {
		List<Drop> list = new ArrayList<>();
		DropChances.all().forEach((name, info) -> {
			if (name.startsWith("Enchanted Book (")) {
				return;
			}
			Map<String, Double> odds = new TreeMap<>(Comparator.comparingInt(SlayerCollectionScreen::romanValue));
			info.slayer().forEach((boss, chance) -> {
				if (Slayer.typeOf(boss).equals(type) && chance < MAX_CHANCE) {
					odds.put(boss.substring(boss.lastIndexOf(' ') + 1), chance);
				}
			});
			if (odds.isEmpty()) {
				return;
			}
			double best = odds.values().stream().mapToDouble(Double::doubleValue).max().orElseThrow();
			int count = (int) logged.stream().filter(name::equals).count();
			list.add(new Drop(name, DropChances.createStack(name), DropTier.fromChance(best), Grades.isGold(name), best,
					odds, info.slayerMeter().get(type), count));
		});
		// Common first, rarest last, like a collection log
		list.sort(Comparator.comparingDouble(Drop::bestChance).reversed());
		drops = list;
		scroll = 0;
	}

	private static int romanValue(String roman) {
		return List.of("I", "II", "III", "IV", "V").indexOf(roman);
	}

	@Override
	protected void init() {
		int buttonWidth = Math.min(110, (width - 20) / Slayer.TYPES.size() - 4);
		int left = (width - Slayer.TYPES.size() * (buttonWidth + 4) + 4) / 2;
		for (int i = 0; i < Slayer.TYPES.size(); i++) {
			String slayer = Slayer.TYPES.get(i);
			addRenderableWidget(Button.builder(Component.literal(shortName(slayer)), b -> {
				type = slayer;
				load();
			}).bounds(left + i * (buttonWidth + 4), 30, buttonWidth, 18).build());
		}
	}

	private static String shortName(String slayer) {
		return slayer.substring(0, slayer.indexOf(' '));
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
		graphics.centeredText(font, Component.literal(type.toUpperCase(Locale.ROOT) + " COLLECTION").withStyle(ChatFormatting.BOLD),
				0, 0, 0xFF000000 | pink());
		pose.popMatrix();

		// Completion bar
		long have = drops.stream().filter(d -> d.count() > 0).count();
		int barWidth = 200;
		int barX = width / 2 - barWidth / 2;
		graphics.fill(barX, 54, barX + barWidth, 62, (0xC0000000 | com.exkor.kittyaddon.menu.ScreenTheme.cardBgRgb()));
		graphics.fill(barX, 54, barX + (int) (barWidth * (drops.isEmpty() ? 0 : have / (double) drops.size())), 62, 0xFF000000 | pink());
		graphics.outline(barX, 54, barWidth, 8, com.exkor.kittyaddon.menu.ScreenTheme.TRACK);
		graphics.text(font, have + " / " + drops.size() + " collected", barX + barWidth + 6, 54, 0xFF000000 | pinkPale(), true);
		graphics.fill(0, TOP - 6, width, TOP - 5, 0xFF000000 | pink());

		int columns = Math.max(1, (width - 20 + GAP) / (CARD_WIDTH + GAP));
		int gridWidth = columns * (CARD_WIDTH + GAP) - GAP;
		int left = (width - gridWidth) / 2;
		int rows = (drops.size() + columns - 1) / columns;
		double maxScroll = Math.max(0, rows * (CARD_HEIGHT + GAP) + 8 - (height - TOP));
		scroll = Mth.clamp(scroll, 0, maxScroll);

		Drop hovered = null;
		graphics.enableScissor(0, TOP, width, height);
		for (int i = 0; i < drops.size(); i++) {
			int x = left + (i % columns) * (CARD_WIDTH + GAP);
			int y = TOP + 4 + (i / columns) * (CARD_HEIGHT + GAP) - (int) scroll;
			if (y + CARD_HEIGHT < TOP || y > height) {
				continue;
			}
			boolean hover = mouseX >= x && mouseX < x + CARD_WIDTH && mouseY >= y && mouseY < y + CARD_HEIGHT && mouseY >= TOP;
			drawCard(graphics, drops.get(i), x, y, hover);
			if (hover) {
				hovered = drops.get(i);
			}
		}
		graphics.disableScissor();

		if (hovered != null) {
			graphics.setTooltipForNextFrame(font, tooltip(hovered), Optional.empty(), mouseX, mouseY);
		}
	}

	private void drawCard(GuiGraphicsExtractor graphics, Drop drop, int x, int y, boolean hover) {
		boolean have = drop.count() > 0;
		int color = drop.gold() ? Grades.GOLD : Grades.color(drop.tier());
		graphics.fill(x, y, x + CARD_WIDTH, y + CARD_HEIGHT, drop.gold() && have ? 0xFF2E2716 : (0xFF000000 | com.exkor.kittyaddon.menu.ScreenTheme.cardBgRgb()));
		graphics.fillGradient(x, y + CARD_HEIGHT / 3, x + CARD_WIDTH, y + CARD_HEIGHT, 0, (have ? 0x60000000 : 0x25000000) | color & 0xFFFFFF);
		graphics.fill(x, y + CARD_HEIGHT - 3, x + CARD_WIDTH, y + CARD_HEIGHT, (have ? 0xFF000000 : 0x60000000) | color);

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x + CARD_WIDTH / 2F - 16, y + 8);
		pose.scale(2F, 2F);
		graphics.item(drop.icon(), 0, 0);
		pose.popMatrix();

		if (have) {
			graphics.text(font, "✔", x + 3, y + 3, 0xFF55FF55, true);
			if (drop.count() > 1) {
				String count = "×" + drop.count();
				graphics.text(font, count, x + CARD_WIDTH - 3 - font.width(count), y + 3, 0xFF000000 | pinkPale(), true);
			}
		} else {
			// Not collected yet: darken the icon and mark it
			graphics.fill(x, y, x + CARD_WIDTH, y + CARD_HEIGHT - 3, 0xA0000000);
			pose.pushMatrix();
			pose.translate(x + CARD_WIDTH / 2F, y + 16);
			pose.scale(2F, 2F);
			graphics.centeredText(font, "?", 0, 0, com.exkor.kittyaddon.menu.ScreenTheme.SUBTEXT_COLOR);
			pose.popMatrix();
		}

		String name = drop.item();
		float scale = Math.min(0.75F, (CARD_WIDTH - 4) / (float) font.width(name));
		pose.pushMatrix();
		pose.translate(x + CARD_WIDTH / 2F, y + CARD_HEIGHT - 14);
		pose.scale(scale, scale);
		graphics.centeredText(font, name, 0, 0, have ? 0xFFFFFFFF : 0xFF8A8A8A);
		pose.popMatrix();

		if (hover) {
			graphics.outline(x - 1, y - 1, CARD_WIDTH + 2, CARD_HEIGHT + 2, 0xFF000000 | pink());
		}
	}

	private List<Component> tooltip(Drop drop) {
		List<Component> lines = new ArrayList<>();
		lines.add(Component.literal(drop.item()).withStyle(ChatFormatting.BOLD));
		int color = drop.gold() ? Grades.GOLD : Grades.color(drop.tier());
		lines.add(Component.literal(drop.gold() ? Grades.GOLD_NAME : Grades.name(drop.tier())).withColor(color));
		lines.add(drop.count() > 0
				? Component.literal("StatTrak™ Drops: " + drop.count()).withColor(0xCF6A32)
				: Component.literal("Not collected yet").withStyle(ChatFormatting.DARK_GRAY));
		drop.odds().forEach((tier, chance) -> lines.add(
				Component.literal("Tier " + tier + ": " + RareDropTracker.formatChance(chance)).withStyle(ChatFormatting.GRAY)));
		if (drop.meterGoal() != null) {
			lines.add(Component.literal(String.format(Locale.ROOT, "RNG meter: %,d XP", drop.meterGoal())).withColor(pink()));
		}
		Double price = Prices.get(DropChances.id(drop.item()));
		if (price != null) {
			lines.add(Component.literal("Worth ~" + Prices.formatCoins(price) + " coins").withStyle(ChatFormatting.GOLD));
		}
		return lines;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		scroll -= scrollY * 24;
		return true;
	}
}
