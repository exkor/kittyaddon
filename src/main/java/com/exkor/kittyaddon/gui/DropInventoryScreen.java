package com.exkor.kittyaddon.gui;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.exkor.kittyaddon.animation.DropTier;
import com.exkor.kittyaddon.animation.Grades;
import com.exkor.kittyaddon.skyblock.DropChances;
import com.exkor.kittyaddon.skyblock.DropLog;
import com.exkor.kittyaddon.skyblock.Prices;
import com.exkor.kittyaddon.skyblock.RareDropTracker;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;

/**
 * CS:GO style inventory of every logged drop: one card per item in its grade color, with how many you've had
 * (StatTrak), odds and value on hover. Sortable and filterable, scrolls with the mouse wheel.
 */
public class DropInventoryScreen extends Screen {
	private static final int CARD_WIDTH = 56;
	private static final int CARD_HEIGHT = 68;
	private static final int GAP = 6;
	private static final int TOP = 58;
	// Accent colors follow the settings menu's UI Customization
	private static int pink() { return com.exkor.kittyaddon.menu.ScreenTheme.accentRgb(); }
	private static int pinkPale() { return com.exkor.kittyaddon.menu.ScreenTheme.accentPaleRgb(); }
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d yyyy, HH:mm", Locale.ROOT);

	private enum Sort {
		RECENT("Recent"), RARITY("Rarity"), VALUE("Value"), COUNT("Count");

		final String label;

		Sort(String label) {
			this.label = label;
		}
	}

	private enum Filter {
		ALL("All", null), DROPS("Drops", "drop"), CHESTS("Chests", "chest"), CROPS("Crops", "crop"), PETS("Pets", "pet");

		final String label;
		final String source;

		Filter(String label, String source) {
			this.label = label;
			this.source = source;
		}
	}

	/** Every drop of one item, merged. */
	private record Stack(String item, ItemStack icon, int count, DropTier tier, boolean gold, String source,
			Double chance, Long meter, double valueEach, double valueTotal, Instant first, Instant last) {
	}

	private final List<Stack> stacks = new ArrayList<>();
	private final int totalDrops;
	private final double totalValue;
	private Sort sort = Sort.RECENT;
	private Filter filter = Filter.ALL;
	private List<Stack> shown = List.of();
	private double scroll;

	public DropInventoryScreen() {
		super(Component.literal("Kitty Inventory"));
		List<DropLog.Entry> entries = DropLog.read();
		totalDrops = entries.size();

		Map<String, List<DropLog.Entry>> byItem = new LinkedHashMap<>();
		for (DropLog.Entry entry : entries) {
			byItem.computeIfAbsent(entry.item(), k -> new ArrayList<>()).add(entry);
		}
		double sum = 0;
		for (Map.Entry<String, List<DropLog.Entry>> group : byItem.entrySet()) {
			List<DropLog.Entry> list = group.getValue();
			DropLog.Entry latest = list.getLast();
			DropTier tier = list.stream().map(DropLog.Entry::tier).max(Comparator.naturalOrder()).orElse(DropTier.RARE);
			double recorded = list.stream().mapToDouble(e -> e.price() != null ? e.price() : 0).sum();
			Double now = Prices.get(DropChances.id(group.getKey()));
			double each = now != null ? now : latest.price() != null ? latest.price() : 0;
			sum += recorded;
			stacks.add(new Stack(group.getKey(), DropChances.createStack(group.getKey()), list.size(), tier,
					Grades.isGold(group.getKey()), latest.source(), latest.chance(), latest.meter(), each, recorded,
					Instant.parse(list.getFirst().time()), Instant.parse(latest.time())));
		}
		totalValue = sum;
		refresh();
	}

	@Override
	protected void init() {
		addRenderableWidget(Button.builder(sortLabel(), button -> {
			sort = Sort.values()[(sort.ordinal() + 1) % Sort.values().length];
			button.setMessage(sortLabel());
			refresh();
		}).bounds(width / 2 - 104, 32, 100, 18).build());
		addRenderableWidget(Button.builder(filterLabel(), button -> {
			filter = Filter.values()[(filter.ordinal() + 1) % Filter.values().length];
			button.setMessage(filterLabel());
			refresh();
		}).bounds(width / 2 + 4, 32, 100, 18).build());
	}

	private Component sortLabel() {
		return Component.literal("Sort: " + sort.label);
	}

	private Component filterLabel() {
		return Component.literal("Show: " + filter.label);
	}

	private void refresh() {
		Comparator<Stack> order = switch (sort) {
			case RECENT -> Comparator.comparing(Stack::last).reversed();
			case RARITY -> Comparator.comparing(Stack::gold).thenComparing(Stack::tier).reversed();
			case VALUE -> Comparator.comparingDouble(Stack::valueEach).reversed();
			case COUNT -> Comparator.comparingInt(Stack::count).reversed();
		};
		shown = stacks.stream()
				.filter(s -> filter.source == null || filter.source.equals(s.source()))
				.sorted(order)
				.toList();
		scroll = 0;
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

		pose(graphics, width / 2F, 8, 1.6F);
		graphics.centeredText(font, Component.literal("KITTY INVENTORY").withStyle(ChatFormatting.BOLD), 0, 0, 0xFF000000 | pink());
		graphics.pose().popMatrix();
		String stats = String.format(Locale.ROOT, "%,d drops  ·  %,d unique  ·  worth ~%s coins when dropped",
				totalDrops, stacks.size(), Prices.formatCoins(totalValue));
		graphics.centeredText(font, stats, width / 2, 22, 0xFF000000 | pinkPale());
		graphics.fill(0, TOP - 6, width, TOP - 5, 0xFF000000 | pink());

		if (shown.isEmpty()) {
			String empty = stacks.isEmpty()
					? "No drops logged yet. They're recorded on SkyBlock (not in singleplayer)."
					: "No " + filter.label.toLowerCase(Locale.ROOT) + " yet.";
			graphics.centeredText(font, empty, width / 2, TOP + 30, com.exkor.kittyaddon.menu.ScreenTheme.SUBTEXT_COLOR);
			return;
		}

		int columns = columns();
		int gridWidth = columns * (CARD_WIDTH + GAP) - GAP;
		int left = (width - gridWidth) / 2;
		scroll = Mth.clamp(scroll, 0, maxScroll());

		Stack hovered = null;
		graphics.enableScissor(0, TOP, width, height);
		for (int i = 0; i < shown.size(); i++) {
			int x = left + (i % columns) * (CARD_WIDTH + GAP);
			int y = TOP + 4 + (i / columns) * (CARD_HEIGHT + GAP) - (int) scroll;
			if (y + CARD_HEIGHT < TOP || y > height) {
				continue;
			}
			boolean hover = mouseX >= x && mouseX < x + CARD_WIDTH && mouseY >= y && mouseY < y + CARD_HEIGHT && mouseY >= TOP;
			drawCard(graphics, shown.get(i), x, y, hover);
			if (hover) {
				hovered = shown.get(i);
			}
		}
		graphics.disableScissor();

		if (hovered != null) {
			graphics.setTooltipForNextFrame(font, tooltip(hovered), Optional.empty(), mouseX, mouseY);
		}
	}

	private void drawCard(GuiGraphicsExtractor graphics, Stack stack, int x, int y, boolean hover) {
		int color = stack.gold() ? Grades.GOLD : Grades.color(stack.tier());
		graphics.fill(x, y, x + CARD_WIDTH, y + CARD_HEIGHT, stack.gold() ? 0xFF2E2716 : (0xFF000000 | com.exkor.kittyaddon.menu.ScreenTheme.cardBgRgb()));
		graphics.fillGradient(x, y + CARD_HEIGHT / 3, x + CARD_WIDTH, y + CARD_HEIGHT, 0, 0x60000000 | color & 0xFFFFFF);
		graphics.fill(x, y + CARD_HEIGHT - 3, x + CARD_WIDTH, y + CARD_HEIGHT, 0xFF000000 | color);

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x + CARD_WIDTH / 2F - 16, y + 8);
		pose.scale(2F, 2F);
		graphics.item(stack.icon(), 0, 0);
		pose.popMatrix();

		if (stack.count() > 1) {
			String count = "×" + stack.count();
			graphics.text(font, count, x + CARD_WIDTH - 3 - font.width(count), y + 3, 0xFF000000 | pinkPale(), true);
		}
		if (stack.gold()) {
			graphics.text(font, "★", x + 3, y + 3, 0xFF000000 | Grades.GOLD, true);
		}

		// Name, shrunk to fit the card
		String name = stack.item();
		float scale = Math.min(0.75F, (CARD_WIDTH - 4) / (float) font.width(name));
		pose(graphics, x + CARD_WIDTH / 2F, y + CARD_HEIGHT - 14, scale);
		graphics.centeredText(font, name, 0, 0, 0xFFFFFFFF);
		graphics.pose().popMatrix();

		if (hover) {
			graphics.outline(x - 1, y - 1, CARD_WIDTH + 2, CARD_HEIGHT + 2, 0xFF000000 | pink());
		}
	}

	private List<Component> tooltip(Stack stack) {
		List<Component> lines = new ArrayList<>();
		lines.add(Component.literal(stack.item()).withStyle(ChatFormatting.BOLD));
		int color = stack.gold() ? Grades.GOLD : Grades.color(stack.tier());
		lines.add(Component.literal(stack.gold() ? Grades.GOLD_NAME : Grades.name(stack.tier())).withColor(color));
		lines.add(Component.literal("StatTrak™ Drops: " + stack.count()).withColor(0xCF6A32));
		if (stack.chance() != null && !"chest".equals(stack.source())) {
			String odds = RareDropTracker.formatChance(stack.chance()) + ("crop".equals(stack.source()) ? " per crop" : " drop chance");
			lines.add(Component.literal(odds).withStyle(ChatFormatting.GRAY));
		} else if (stack.meter() != null) {
			lines.add(Component.literal(String.format(Locale.ROOT, "RNG meter: %,d score", stack.meter())).withStyle(ChatFormatting.GRAY));
		}
		if (stack.valueEach() > 0) {
			lines.add(Component.literal("Worth ~" + Prices.formatCoins(stack.valueEach()) + " coins each").withStyle(ChatFormatting.GOLD));
		}
		if (stack.valueTotal() > 0 && stack.count() > 1) {
			lines.add(Component.literal("~" + Prices.formatCoins(stack.valueTotal()) + " total when dropped").withStyle(ChatFormatting.GOLD));
		}
		lines.add(Component.literal("Last: " + date(stack.last())).withStyle(ChatFormatting.DARK_GRAY));
		if (stack.count() > 1) {
			lines.add(Component.literal("First: " + date(stack.first())).withStyle(ChatFormatting.DARK_GRAY));
		}
		return lines;
	}

	private static String date(Instant instant) {
		return LocalDateTime.ofInstant(instant, ZoneId.systemDefault()).format(DATE);
	}

	private int columns() {
		return Math.max(1, (width - 20 + GAP) / (CARD_WIDTH + GAP));
	}

	private double maxScroll() {
		int rows = (shown.size() + columns() - 1) / columns();
		return Math.max(0, rows * (CARD_HEIGHT + GAP) + 8 - (height - TOP));
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		scroll = Mth.clamp(scroll - scrollY * 24, 0, maxScroll());
		return true;
	}

	/** Pushes a pose translated to (x, y) and scaled; the caller pops it. */
	private static void pose(GuiGraphicsExtractor graphics, float x, float y, float scale) {
		graphics.pose().pushMatrix();
		graphics.pose().translate(x, y);
		graphics.pose().scale(scale, scale);
	}
}
