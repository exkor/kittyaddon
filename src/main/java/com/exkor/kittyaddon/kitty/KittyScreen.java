package com.exkor.kittyaddon.kitty;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.kitty.KittySprite.Accessory;
import com.exkor.kittyaddon.kitty.KittySprite.Coat;
import com.exkor.kittyaddon.kitty.KittySprite.Eyes;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.joml.Matrix3x2fStack;

/**
 * Your cat's card and wardrobe: a big portrait (click it to pet), name, level and XP, how full it is, its mood,
 * a few stats, and every coat and hat to try on, with locked ones showing what unlocks them.
 */
public class KittyScreen extends Screen {
	// Accent colors follow the settings menu's UI Customization
	private static int pink() { return 0xFF000000 | com.exkor.kittyaddon.menu.ScreenTheme.accentRgb(); }
	private static int pinkPale() { return 0xFF000000 | com.exkor.kittyaddon.menu.ScreenTheme.accentPaleRgb(); }
	private static final int CELL = 28;

	private record Cell(int x, int y, Object item) {
	}

	private final List<Cell> cells = new ArrayList<>();
	private int portraitX;
	private int portraitY;
	private int portraitScale;

	public KittyScreen() {
		super(Component.literal("Kitty"));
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
		KittyData data = KittyData.get();
		KittyConfig config = KittyConfig.get();
		Matrix3x2fStack pose = graphics.pose();

		int left = Math.max(8, width / 2 - 210);
		int leftWidth = 150;
		int right = left + leftWidth + 16;

		// Portrait
		portraitScale = height > 300 ? 6 : 5;
		portraitX = left + leftWidth / 2 - 7 * portraitScale;
		portraitY = 46;
		graphics.fill(left, 8, left + leftWidth, height - 8, 0x60000000);
		graphics.outline(left, 8, leftWidth, height - 16, com.exkor.kittyaddon.menu.ScreenTheme.TRACK);
		pose.pushMatrix();
		pose.translate(portraitX, portraitY);
		Kitty.drawPortrait(graphics, coat(config), accessory(config), Kitty.currentEyes(), portraitScale);
		pose.popMatrix();

		int y = portraitY + 15 * portraitScale + 8;
		pose.pushMatrix();
		pose.translate(left + leftWidth / 2F, y);
		pose.scale(1.5F, 1.5F);
		graphics.centeredText(font, Component.literal(data.name).withStyle(ChatFormatting.BOLD), 0, 0, pink());
		pose.popMatrix();
		y += 16;
		graphics.centeredText(font, "Level " + data.level() + (data.level() >= KittyData.MAX_LEVEL ? " (max)" : ""), left + leftWidth / 2, y, pinkPale());
		y += 11;
		bar(graphics, left + 10, y, leftWidth - 20, data.progress(), pink(), String.format(Locale.ROOT, "%,d XP", data.xp));
		y += 16;
		int fullColor = data.hunger < 30 ? 0xFFFF5555 : data.hunger < 60 ? 0xFFFFC233 : 0xFF55FF55;
		bar(graphics, left + 10, y, leftWidth - 20, data.hunger / 100F, fullColor, "Full " + Math.round(data.hunger) + "%");
		y += 16;
		graphics.centeredText(font, "Mood: " + Kitty.moodName(), left + leftWidth / 2, y, 0xFFDDDDDD);
		graphics.centeredText(font, "click to pet ♥", left + leftWidth / 2, height - 20, com.exkor.kittyaddon.menu.ScreenTheme.SUBTEXT_COLOR);

		// Stats
		int ry = 14;
		graphics.text(font, Component.literal("STATS").withStyle(ChatFormatting.BOLD), right, ry, pink(), true);
		ry += 12;
		long days = Duration.ofMillis(System.currentTimeMillis() - data.adoptedMs).toDays();
		ry = stat(graphics, right, ry, "Together", days == 0 ? "since today" : days + (days == 1 ? " day" : " days"));
		ry = stat(graphics, right, ry, "Times petted", String.format(Locale.ROOT, "%,d", data.petted));
		ry = stat(graphics, right, ry, "Drops celebrated", String.format(Locale.ROOT, "%,d", data.celebrated));
		ry = stat(graphics, right, ry, "Gifts brought", data.giftCount() == 0 ? "none yet" : String.format(Locale.ROOT, "%,d", data.giftCount()));
		ry = stat(graphics, right, ry, "Luckiest moment", data.luckiestItem == null ? "not yet!" : data.luckiestItem);
		if (data.luckiestOdds != null) {
			// The odds on their own line, under the item
			graphics.text(font, data.luckiestOdds, right + 100, ry, 0xFF8A8A8A, true);
			ry += 11;
		}
		ry += 6;

		// Wardrobe
		cells.clear();
		Object hovered = null;
		graphics.text(font, Component.literal("COATS").withStyle(ChatFormatting.BOLD), right, ry, pink(), true);
		ry += 12;
		int perRow = Math.max(1, Math.min(5, (width - right - 8) / (CELL + 4)));
		Coat[] coats = Coat.values();
		for (int i = 0; i < coats.length; i++) {
			int cx = right + (i % perRow) * (CELL + 4);
			int cy = ry + (i / perRow) * (CELL + 4);
			boolean selected = coat(config) == coats[i];
			boolean unlocked = data.hasCoat(coats[i]);
			if (drawCell(graphics, cx, cy, mouseX, mouseY, selected, unlocked)) {
				hovered = coats[i];
			}
			pose.pushMatrix();
			pose.translate(cx + 6, cy + 9);
			Kitty.drawPortrait(graphics, coats[i], Accessory.NONE, Eyes.OPEN, 1);
			pose.popMatrix();
			lockOverlay(graphics, cx, cy, unlocked, coats[i].seasonal() ? "★" : "Lv" + coats[i].level);
			cells.add(new Cell(cx, cy, coats[i]));
		}
		ry += ((coats.length + perRow - 1) / perRow) * (CELL + 4) + 6;

		graphics.text(font, Component.literal("HATS").withStyle(ChatFormatting.BOLD), right, ry, pink(), true);
		ry += 12;
		Accessory[] accessories = Accessory.values();
		for (int i = 0; i < accessories.length; i++) {
			int cx = right + (i % perRow) * (CELL + 4);
			int cy = ry + (i / perRow) * (CELL + 4);
			boolean selected = accessory(config) == accessories[i];
			boolean unlocked = data.hasAccessory(accessories[i]);
			if (drawCell(graphics, cx, cy, mouseX, mouseY, selected, unlocked)) {
				hovered = accessories[i];
			}
			pose.pushMatrix();
			pose.translate(cx + 6, cy + 11);
			Kitty.drawPortrait(graphics, coat(config), accessories[i], Eyes.OPEN, 1);
			pose.popMatrix();
			lockOverlay(graphics, cx, cy, unlocked, accessories[i].level() > 0 ? "Lv" + accessories[i].level() : "★");
			cells.add(new Cell(cx, cy, accessories[i]));
		}

		if (hovered != null) {
			graphics.setTooltipForNextFrame(font, tooltip(hovered, data), Optional.empty(), mouseX, mouseY);
		}
	}

	private static Coat coat(KittyConfig config) {
		return config.kittyCoat != null && KittyData.get().hasCoat(config.kittyCoat) ? config.kittyCoat : Coat.BLACK;
	}

	private static Accessory accessory(KittyConfig config) {
		return config.kittyAccessory != null && KittyData.get().hasAccessory(config.kittyAccessory) ? config.kittyAccessory : Accessory.NONE;
	}

	private List<Component> tooltip(Object item, KittyData data) {
		List<Component> lines = new ArrayList<>();
		if (item instanceof Coat coat) {
			lines.add(Component.literal(coat.nickname).withStyle(ChatFormatting.BOLD));
			lines.add(Component.literal(coat.label + " coat").withStyle(ChatFormatting.GRAY));
			if (data.hasCoat(coat)) {
				lines.add(Component.literal("Click to wear").withStyle(ChatFormatting.GREEN));
			} else if (coat.seasonal()) {
				lines.add(Component.literal("Seasonal: " + KittyData.milestone(coat)).withStyle(ChatFormatting.GOLD));
				lines.add(Component.literal("Next one in " + SkyBlockCalendar.untilText(coat)).withStyle(ChatFormatting.GRAY));
			} else {
				lines.add(Component.literal("Unlocks at level " + coat.level).withStyle(ChatFormatting.RED));
				String milestone = KittyData.milestone(coat);
				if (milestone != null) {
					lines.add(Component.literal("or early: " + milestone + " (" + data.milestoneProgress(coat) + ")").withStyle(ChatFormatting.GOLD));
				}
			}
		} else if (item instanceof Accessory accessory) {
			lines.add(Component.literal(accessory.label).withStyle(ChatFormatting.BOLD));
			lines.add(data.hasAccessory(accessory) ? Component.literal("Click to wear").withStyle(ChatFormatting.GREEN)
					: Component.literal("Unlocks with: " + accessory.requirement).withStyle(ChatFormatting.RED));
		}
		return lines;
	}

	private int stat(GuiGraphicsExtractor graphics, int x, int y, String label, String value) {
		graphics.text(font, label, x, y, 0xFFAAAAAA, true);
		graphics.text(font, value, x + 100, y, 0xFFFFFFFF, true);
		return y + 11;
	}

	private void bar(GuiGraphicsExtractor graphics, int x, int y, int w, float progress, int color, String label) {
		graphics.fill(x, y, x + w, y + 10, (0xC0000000 | com.exkor.kittyaddon.menu.ScreenTheme.cardBgRgb()));
		graphics.fill(x, y, x + (int) (w * Math.min(Math.max(progress, 0F), 1F)), y + 10, color);
		graphics.outline(x, y, w, 10, com.exkor.kittyaddon.menu.ScreenTheme.TRACK);
		graphics.centeredText(font, label, x + w / 2, y + 1, 0xFFFFFFFF);
	}

	/** Returns whether it's hovered. */
	private boolean drawCell(GuiGraphicsExtractor graphics, int x, int y, int mouseX, int mouseY, boolean selected, boolean unlocked) {
		boolean hover = mouseX >= x && mouseX < x + CELL && mouseY >= y && mouseY < y + CELL;
		graphics.fill(x, y, x + CELL, y + CELL, hover && unlocked ? com.exkor.kittyaddon.menu.ScreenTheme.brighten(0xFF000000 | com.exkor.kittyaddon.menu.ScreenTheme.cardBgRgb(), 22) : com.exkor.kittyaddon.menu.ScreenTheme.brighten(0xFF000000 | com.exkor.kittyaddon.menu.ScreenTheme.cardBgRgb(), 8));
		graphics.outline(x, y, CELL, CELL, selected ? pink() : com.exkor.kittyaddon.menu.ScreenTheme.TRACK);
		return hover;
	}

	/** Dims a locked item and says what it needs ("Lv8", or ★ for drop unlocks). */
	private void lockOverlay(GuiGraphicsExtractor graphics, int x, int y, boolean unlocked, String label) {
		if (!unlocked) {
			graphics.fill(x + 1, y + 1, x + CELL - 1, y + CELL - 1, 0xB0000000);
			graphics.centeredText(font, label, x + CELL / 2, y + CELL / 2 - 4, 0xFFFFB3D9);
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x();
		double my = event.y();
		if (mx >= portraitX && mx < portraitX + 16 * portraitScale && my >= portraitY - 6 * portraitScale && my < portraitY + 15 * portraitScale) {
			Kitty.pet();
			return true;
		}
		KittyConfig config = KittyConfig.get();
		KittyData data = KittyData.get();
		for (Cell cell : cells) {
			if (mx >= cell.x() && mx < cell.x() + CELL && my >= cell.y() && my < cell.y() + CELL) {
				if (cell.item() instanceof Coat coat && data.hasCoat(coat)) {
					config.kittyCoat = coat;
				} else if (cell.item() instanceof Accessory accessory && data.hasAccessory(accessory)) {
					config.kittyAccessory = accessory;
				} else {
					return true;
				}
				KittyConfig.save();
				return true;
			}
		}
		return super.mouseClicked(event, doubleClick);
	}
}
