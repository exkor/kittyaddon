package com.exkor.kittyaddon.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import com.exkor.kittyaddon.animation.ChestReveal;
import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.mixin.AbstractContainerScreenAccessor;
import com.exkor.kittyaddon.skyblock.ItemValue;
import com.exkor.kittyaddon.skyblock.Prices;
import com.exkor.kittyaddon.skyblock.SkyBlockState;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * Profit panel next to dungeon and Kuudra reward chests: each item's live price, what opening costs (coins, a
 * Dungeon Chest Key, a Kuudra key) and what's left. In the Croesus run menu it values every chest from its lore,
 * outlines the most profitable one in green, and dims chests that are already opened.
 */
public final class ChestProfit {
	/** Chest buttons in the Croesus run menu: "Bedrock", "Paid Chest". */
	private static final Pattern CROESUS_CHEST = Pattern.compile("^(Wood|Gold|Diamond|Emerald|Obsidian|Bedrock|Free|Paid)(?: Chest)?$");
	private static final int PAD = 5;
	private static final int ROW = 10;
	private static final int GREEN = 0xFF55FF55;
	private static final int RED = 0xFFFF5555;
	private static final int GOLD = 0xFFFFAA00;
	private static final int DIM = 0xFF808088;

	/**
	 * @param value coins, {@code null} when there's no price
	 * @param note  shown instead of the value, or {@code null}
	 */
	private record Line(String label, Double value, int labelColor, String note) {
		Line(String label, Double value, int labelColor) {
			this(label, value, labelColor, null);
		}

		String valueText() {
			return note != null ? note : format(value);
		}
	}

	/** A chest in the Croesus menu. {@code profit} is {@code null} once opened. */
	private record CroesusChest(Slot slot, String name, Double profit, int unpriced) {
	}

	private ChestProfit() {
	}

	/** Called from the screen overlay, under the animations. */
	public static void render(Screen screen, GuiGraphicsExtractor graphics) {
		KittyConfig config = KittyConfig.get();
		if (!config.chestProfit || !(screen instanceof AbstractContainerScreen<?> container) || ChestReveal.isCovering(screen)) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		if (!SkyBlockState.isOnSkyBlock() && !client.hasSingleplayerServer()) {
			return;
		}
		String title = SkyBlockState.clean(screen.getTitle().getString());
		if (ChestReveal.isRewardChest(title)) {
			renderRewardChest(container, graphics, title.replaceAll("(?: Chest)+$", "") + " Chest");
		} else if (config.croesusProfit && ChestReveal.isCroesusRun(title)) {
			renderCroesus(container, graphics);
		}
	}

	private static void renderRewardChest(AbstractContainerScreen<?> container, GuiGraphicsExtractor graphics, String title) {
		List<Line> items = new ArrayList<>();
		double revenue = 0;
		double cost = 0;
		boolean costKnown = true;
		boolean hasCost = false;
		for (Slot slot : chestSlots(container)) {
			ItemStack stack = slot.getItem();
			if (stack.isEmpty()) {
				continue;
			}
			List<String> lore = lore(stack);
			int costAt = lore.indexOf("Cost");
			if (costAt >= 0) {
				// The "Open Reward Chest" button lists what opening takes
				for (String line : lore.subList(costAt + 1, lore.size())) {
					if (line.isEmpty()) {
						break;
					}
					Double price = ItemValue.cost(line);
					if (price != null) {
						hasCost = true;
						if (price.isNaN()) {
							costKnown = false;
						} else {
							cost += price;
						}
					}
				}
				continue;
			}
			Double value = ItemValue.ofStack(stack);
			if (value == null && ItemValue.id(stack) == null) {
				// Glass panes and menu buttons
				continue;
			}
			String name = SkyBlockState.clean(stack.getHoverName().getString());
			if (name.equals("Enchanted Book") && !lore.isEmpty() && !lore.getFirst().isEmpty()) {
				// Books are all "Enchanted Book"; the first lore line says which
				name = lore.getFirst();
				if (value == null) {
					value = ItemValue.ofName(name);
				}
			}
			if (stack.getCount() > 1) {
				name += " x" + stack.getCount();
			}
			items.add(new Line(name, value, 0xFFFFFFFF));
			if (value != null) {
				revenue += value;
			}
		}
		if (items.isEmpty() && !hasCost) {
			return;
		}

		List<Line> lines = new ArrayList<>(items);
		if (hasCost) {
			lines.add(new Line("Cost", costKnown ? -cost : null, RED));
		}
		double profit = revenue - cost;
		Line total = new Line("Profit", costKnown ? profit : null, profit >= 0 ? GREEN : RED);
		drawPanel(container, graphics, title + " Profit", lines, total);
	}

	private static void renderCroesus(AbstractContainerScreen<?> container, GuiGraphicsExtractor graphics) {
		List<CroesusChest> chests = new ArrayList<>();
		for (Slot slot : chestSlots(container)) {
			ItemStack stack = slot.getItem();
			String name = SkyBlockState.clean(stack.getHoverName().getString());
			if (stack.isEmpty() || !CROESUS_CHEST.matcher(name).matches()) {
				continue;
			}
			chests.add(parseCroesusChest(slot, name.replace(" Chest", "") + " Chest", lore(stack)));
		}
		if (chests.isEmpty()) {
			return;
		}

		CroesusChest best = chests.stream()
				.filter(c -> c.profit() != null)
				.max((a, b) -> Double.compare(a.profit(), b.profit()))
				.orElse(null);
		AbstractContainerScreenAccessor window = (AbstractContainerScreenAccessor) container;
		List<Line> lines = new ArrayList<>();
		for (CroesusChest chest : chests) {
			int x = window.kittyaddon$leftPos() + chest.slot().x;
			int y = window.kittyaddon$topPos() + chest.slot().y;
			if (chest.profit() == null) {
				graphics.fill(x, y, x + 16, y + 16, 0xA0000000);
				lines.add(new Line(chest.name(), null, DIM, "opened"));
				continue;
			}
			if (chest == best) {
				graphics.outline(x - 1, y - 1, 18, 18, GREEN);
				graphics.outline(x - 2, y - 2, 20, 20, 0x8055FF55);
			}
			String label = (chest == best ? "★ " : "") + chest.name() + (chest.unpriced() > 0 ? " (" + chest.unpriced() + " unpriced)" : "");
			lines.add(new Line(label, chest.profit(), chest == best ? GREEN : 0xFFFFFFFF));
		}
		Line total = best != null ? new Line("Best: " + best.name(), best.profit(), best.profit() >= 0 ? GREEN : RED) : null;
		drawPanel(container, graphics, "Croesus Profit", lines, total);
	}

	/** Values a Croesus chest from its lore: loot lines first, then "Cost" and what it takes. */
	private static CroesusChest parseCroesusChest(Slot slot, String name, List<String> lore) {
		if (lore.stream().anyMatch(line -> line.contains("Already opened"))) {
			return new CroesusChest(slot, name, null, 0);
		}
		double profit = 0;
		int unpriced = 0;
		boolean inCost = false;
		for (String line : lore) {
			if (line.equals("Cost")) {
				inCost = true;
				continue;
			}
			if (line.isEmpty()) {
				if (inCost) {
					break;
				}
				continue;
			}
			if (inCost) {
				Double cost = ItemValue.cost(line);
				if (cost != null && !cost.isNaN()) {
					profit -= cost;
				}
			} else if (ItemValue.isItem(line)) {
				Double value = ItemValue.ofName(line);
				if (value != null) {
					profit += value;
				} else {
					unpriced++;
				}
			}
		}
		return new CroesusChest(slot, name, profit, unpriced);
	}

	/** Draws the panel to the right of the chest window, or to the left when there's no room. */
	private static void drawPanel(AbstractContainerScreen<?> container, GuiGraphicsExtractor graphics, String title, List<Line> lines, Line total) {
		Font font = Minecraft.getInstance().font;
		int width = font.width(title);
		for (Line line : lines) {
			width = Math.max(width, font.width(line.label()) + 12 + font.width(line.valueText()));
		}
		if (total != null) {
			width = Math.max(width, font.width(total.label()) + 12 + font.width(total.valueText()));
		}
		width += PAD * 2;
		int height = PAD * 2 + 12 + lines.size() * ROW + (total != null ? ROW + 4 : 0);

		// Beside the window on whichever side has more room, shrunk if it doesn't fit (small windows, big GUI scale)
		AbstractContainerScreenAccessor window = (AbstractContainerScreenAccessor) container;
		int right = window.kittyaddon$leftPos() + window.kittyaddon$imageWidth() + 6;
		int rightSpace = graphics.guiWidth() - 4 - right;
		int leftSpace = window.kittyaddon$leftPos() - 6 - 4;
		int space = Math.max(rightSpace, leftSpace);
		float scale = Math.max(0.5F, Math.min(1F, space / (float) width));
		int scaledWidth = (int) Math.ceil(width * scale);
		int x = rightSpace >= leftSpace ? right : window.kittyaddon$leftPos() - 6 - scaledWidth;
		int y = Math.max(4, window.kittyaddon$topPos());

		var pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x, y);
		pose.scale(scale, scale);
		x = 0;
		y = 0;
		int accent = Theme.accent(0);
		// Opaque: the HUD (ArrayList) is drawn under open screens and would show through
		graphics.fill(x, y, x + width, y + height, 0xFF141418);
		graphics.fill(x, y, x + width, y + 1, Theme.argb(0xFF, accent));
		graphics.text(font, title, x + PAD, y + PAD, Theme.argb(0xFF, accent), true);
		int rowY = y + PAD + 12;
		for (Line line : lines) {
			drawLine(graphics, font, line, x, rowY, width);
			rowY += ROW;
		}
		if (total != null) {
			graphics.fill(x + PAD, rowY + 1, x + width - PAD, rowY + 2, 0x60FFFFFF);
			drawLine(graphics, font, total, x, rowY + 4, width);
		}
		pose.popMatrix();
	}

	private static void drawLine(GuiGraphicsExtractor graphics, Font font, Line line, int x, int y, int width) {
		graphics.text(font, line.label(), x + PAD, y, line.labelColor(), true);
		String value = line.valueText();
		int color = line.value() == null ? DIM : line.value() < 0 ? RED : line.labelColor() == GREEN ? GREEN : GOLD;
		graphics.text(font, value, x + width - PAD - font.width(value), y, color, true);
	}

	private static String format(Double coins) {
		if (coins == null) {
			return "?";
		}
		return (coins < 0 ? "-" : "") + Prices.formatCoins(Math.abs(coins));
	}

	private static List<Slot> chestSlots(AbstractContainerScreen<?> container) {
		return container.getMenu().slots.stream().filter(slot -> !(slot.container instanceof Inventory)).toList();
	}

	private static List<String> lore(ItemStack stack) {
		ItemLore lore = stack.get(DataComponents.LORE);
		return lore == null ? List.of() : lore.lines().stream().map(line -> SkyBlockState.clean(line.getString())).toList();
	}
}
