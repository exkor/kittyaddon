package com.exkor.kittyaddon.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.mixin.AbstractContainerScreenAccessor;
import com.exkor.kittyaddon.skyblock.Garden;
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
 * Garden visitor offers: next to a visitor's menu, what the items they want cost to buy on the bazaar, what the
 * rewards are worth, coins per copper, and a verdict; the Accept Offer button is outlined green, yellow or red.
 * The offer is read from the Accept Offer button's lore ("Items Required:" then "Rewards:").
 */
public final class VisitorHelper {
	private static final Pattern REQUIRED = Pattern.compile("^(.+?)(?: x([\\d,]+))?$");
	private static final Pattern REWARD = Pattern.compile("^\\+?([\\d,.]+[kM]?)x? (.+)$");
	private static final int PAD = 5;
	private static final int ROW = 10;
	private static final int GREEN = 0xFF55FF55;
	private static final int YELLOW = 0xFFFFFF55;
	private static final int RED = 0xFFFF5555;
	private static final int GOLD = 0xFFFFAA00;
	private static final int DIM = 0xFF9A9AA4;

	private record Line(String label, String value, int labelColor, int valueColor) {
	}

	private VisitorHelper() {
	}

	/** Called from the screen overlay. */
	public static void render(Screen screen, GuiGraphicsExtractor graphics) {
		if (!KittyConfig.get().visitorHelper || !(screen instanceof AbstractContainerScreen<?> container)) {
			return;
		}
		if (!Garden.inGarden() && !Minecraft.getInstance().hasSingleplayerServer()) {
			return;
		}
		Slot accept = null;
		List<String> lore = List.of();
		for (Slot slot : container.getMenu().slots) {
			if (slot.container instanceof Inventory) {
				continue;
			}
			ItemStack stack = slot.getItem();
			if (!stack.isEmpty() && SkyBlockState.clean(stack.getHoverName().getString()).equals("Accept Offer")) {
				List<String> lines = lore(stack);
				if (lines.stream().anyMatch(l -> l.startsWith("Items Required"))) {
					accept = slot;
					lore = lines;
					break;
				}
			}
		}
		if (accept == null) {
			return;
		}

		List<Line> lines = new ArrayList<>();
		double cost = 0;
		boolean costKnown = true;
		double copper = 0;
		double rewardValue = 0;
		boolean rareReward = false;
		boolean rewards = false;
		lines.add(new Line("Wants", "", 0xFFFFB3D9, 0));
		for (String raw : lore) {
			String line = raw.strip();
			if (line.isEmpty() || line.startsWith("Items Required") || line.startsWith("Click") || line.startsWith("Missing")
					|| line.startsWith("You ") || line.startsWith("Right-click")) {
				continue;
			}
			if (line.startsWith("Rewards")) {
				rewards = true;
				lines.add(new Line("Cost", costKnown ? Prices.formatCoins(cost) : "?", RED, RED));
				lines.add(new Line("Rewards", "", 0xFFFFB3D9, 0));
				continue;
			}
			if (!rewards) {
				Matcher m = REQUIRED.matcher(line);
				if (!m.matches()) {
					continue;
				}
				String name = m.group(1);
				int amount = m.group(2) != null ? Integer.parseInt(m.group(2).replace(",", "")) : 1;
				Double each = Prices.buy(ItemValue.idOf(name));
				if (each == null) {
					costKnown = false;
				} else {
					cost += each * amount;
				}
				lines.add(new Line(name + " x" + amount, each != null ? Prices.formatCoins(each * amount) : "?", 0xFFFFFFFF, each != null ? GOLD : DIM));
				continue;
			}
			Matcher m = REWARD.matcher(line);
			String name = m.matches() ? m.group(2) : line;
			double amount = m.matches() ? parseAmount(m.group(1)) : 1;
			if (name.equals("Copper")) {
				copper += amount;
				lines.add(new Line("Copper", format(amount), 0xFFE07A3A, 0xFFE07A3A));
			} else if (name.contains("Experience") || name.contains("XP") || name.equals("Bits") || name.contains("Wisdom")) {
				lines.add(new Line(name, format(amount), DIM, DIM));
			} else {
				Double value = ItemValue.ofName(name);
				if (value != null) {
					rewardValue += value * amount;
				}
				// Anything that isn't copper or XP is one of the rare visitor drops
				rareReward = true;
				lines.add(new Line("★ " + name, value != null ? Prices.formatCoins(value * amount) : "?", 0xFFFF55FF, GOLD));
			}
		}

		// Verdict: worth it if the rewards pay for themselves or copper comes cheap enough
		double maxPerCopper = KittyConfig.get().visitorCoinsPerCopper;
		double perCopper = copper > 0 ? cost / copper : Double.POSITIVE_INFINITY;
		int verdictColor;
		String verdict;
		if (!costKnown) {
			verdict = "Unknown price";
			verdictColor = DIM;
		} else if (rewardValue >= cost || rareReward && rewardValue == 0) {
			verdict = rareReward ? "Rare reward!" : "Profit";
			verdictColor = GREEN;
		} else if (perCopper <= maxPerCopper) {
			verdict = "Worth it";
			verdictColor = GREEN;
		} else if (perCopper <= maxPerCopper * 2) {
			verdict = "Meh";
			verdictColor = YELLOW;
		} else {
			verdict = "Skip";
			verdictColor = RED;
		}
		if (copper > 0 && costKnown) {
			lines.add(new Line("Per copper", Prices.formatCoins(perCopper), DIM, verdictColor));
		}
		lines.add(new Line(verdict, "", verdictColor, 0));

		AbstractContainerScreenAccessor window = (AbstractContainerScreenAccessor) container;
		int sx = window.kittyaddon$leftPos() + accept.x;
		int sy = window.kittyaddon$topPos() + accept.y;
		graphics.outline(sx - 1, sy - 1, 18, 18, verdictColor);
		graphics.outline(sx - 2, sy - 2, 20, 20, verdictColor & 0x80FFFFFF);
		drawPanel(container, graphics, SkyBlockState.clean(screen.getTitle().getString()), lines);
	}

	private static double parseAmount(String text) {
		double multiplier = text.endsWith("k") ? 1_000 : text.endsWith("M") ? 1_000_000 : 1;
		try {
			return Double.parseDouble(text.replaceAll("[kM,]", "")) * multiplier;
		} catch (NumberFormatException e) {
			return 1;
		}
	}

	private static String format(double amount) {
		return amount == Math.rint(amount) && amount < 10_000 ? String.format(Locale.ROOT, "%,d", (long) amount) : Prices.formatCoins(amount);
	}

	private static void drawPanel(AbstractContainerScreen<?> container, GuiGraphicsExtractor graphics, String title, List<Line> lines) {
		Font font = Minecraft.getInstance().font;
		int width = font.width(title);
		for (Line line : lines) {
			width = Math.max(width, font.width(line.label()) + 12 + font.width(line.value()));
		}
		width += PAD * 2;
		int height = PAD * 2 + 12 + lines.size() * ROW;

		AbstractContainerScreenAccessor window = (AbstractContainerScreenAccessor) container;
		int right = window.kittyaddon$leftPos() + window.kittyaddon$imageWidth() + 6;
		int rightSpace = graphics.guiWidth() - 4 - right;
		int leftSpace = window.kittyaddon$leftPos() - 10;
		float scale = Math.max(0.5F, Math.min(1F, Math.max(rightSpace, leftSpace) / (float) width));
		int x = rightSpace >= leftSpace ? right : window.kittyaddon$leftPos() - 6 - (int) Math.ceil(width * scale);
		int y = Math.max(4, window.kittyaddon$topPos());

		var pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x, y);
		pose.scale(scale, scale);
		int accent = Theme.accent(0);
		graphics.fill(0, 0, width, height, 0xFF141418);
		graphics.fill(0, 0, width, 1, Theme.argb(0xFF, accent));
		graphics.text(font, title, PAD, PAD, Theme.argb(0xFF, accent), true);
		int rowY = PAD + 12;
		for (Line line : lines) {
			graphics.text(font, line.label(), PAD, rowY, line.labelColor(), true);
			graphics.text(font, line.value(), width - PAD - font.width(line.value()), rowY, line.valueColor(), true);
			rowY += ROW;
		}
		pose.popMatrix();
	}

	private static List<String> lore(ItemStack stack) {
		ItemLore lore = stack.get(DataComponents.LORE);
		return lore == null ? List.of() : lore.lines().stream().map(line -> SkyBlockState.clean(line.getString())).toList();
	}
}
