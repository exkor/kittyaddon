package com.exkor.kittyaddon.gui;

import java.util.ArrayList;
import java.util.List;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.config.KittyConfig.PanelState;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * Click GUI in the style of the old 1.12 utility clients: one draggable panel per category, enabled modules
 * filled with the accent color. Left click toggles a module, right click expands its settings; right click a
 * panel header to collapse it. Scroll moves all panels.
 */
public class ClickGui extends Screen {
	private static final int PANEL_WIDTH = 112;
	private static final int HEADER = 16;
	private static final int ROW = 14;
	private static final int GAP = 8;

	private final List<Panel> panels = new ArrayList<>();
	private Panel dragging;
	private int dragOffsetX;
	private int dragOffsetY;
	private Setting.Number slider;
	private int sliderX;
	/** The color setting whose picker is open (one at a time), and what's being dragged in it. */
	private Setting.ColorPick openColor;
	private float pickerHue;
	private enum PickMode { NONE, SQUARE, HUE }
	private PickMode pickMode = PickMode.NONE;
	private int pickerX;
	private int pickerY;
	private static final int PICKER_H = 58;
	private static final int SQUARE_W = PANEL_WIDTH - 26;
	private static final int SQUARE_H = 50;
	private String hoveredDescription;

	/** Panels that have no saved position yet; they get placed in {@link #init()}, once the screen size is known. */
	private final List<Panel> unplaced = new ArrayList<>();

	public ClickGui() {
		super(Component.literal("KittyAddon"));
		for (Module.Category category : Module.Category.values()) {
			List<Module> modules = Modules.ALL.stream().filter(m -> m.category() == category).toList();
			boolean fresh = !KittyConfig.get().panels.containsKey(category.name());
			PanelState state = KittyConfig.get().panels.computeIfAbsent(category.name(), name -> new PanelState(0, top()));
			// Keep headers clear of the watermark (older configs put them at y=10)
			state.y = Math.max(state.y, top());
			Panel panel = new Panel(category, modules, state);
			panels.add(panel);
			if (fresh || state.x == 0) {
				unplaced.add(panel);
			}
		}
	}

	/** Puts a new panel in the first free spot, left to right, wrapping to a new row when the screen is full. */
	private void place(Panel panel) {
		int rowHeight = 110;
		for (int y = top(); y < Math.max(height - HEADER, top() + 1); y += rowHeight) {
			for (int x = 10; x + PANEL_WIDTH <= Math.max(width, PANEL_WIDTH + 10); x += PANEL_WIDTH + GAP) {
				int px = x;
				int py = y;
				boolean free = panels.stream().filter(other -> other != panel && !unplaced.contains(other))
						.noneMatch(other -> Math.abs(other.state.x - px) < PANEL_WIDTH && Math.abs(other.state.y - py) < rowHeight - 10);
				if (free) {
					panel.state.x = px;
					panel.state.y = py;
					return;
				}
			}
		}
		panel.state.x = 10;
		panel.state.y = top();
	}

	private static final class Panel {
		final Module.Category category;
		final List<Module> modules;
		final PanelState state;
		final List<Module> expanded = new ArrayList<>();

		Panel(Module.Category category, List<Module> modules, PanelState state) {
			this.category = category;
			this.modules = modules;
			this.state = state;
		}
	}

	@Override
	protected void init() {
		for (Panel panel : List.copyOf(unplaced)) {
			place(panel);
			unplaced.remove(panel);
		}
		// Runs on open and on every resize: pull panels that ended up off-screen (e.g. after shrinking the
		// window) back into view so they can still be reached
		for (Panel panel : panels) {
			panel.state.x = Mth.clamp(panel.state.x, 0, Math.max(width - PANEL_WIDTH, 0));
			panel.state.y = Mth.clamp(panel.state.y, top(), Math.max(height - HEADER, top()));
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		// A light dim instead of the vanilla blur, so the game stays visible behind the panels
		graphics.fill(0, 0, width, height, 0x50000000);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		hoveredDescription = null;
		for (Panel panel : panels) {
			drawPanel(graphics, panel, mouseX, mouseY);
		}
		if (hoveredDescription != null) {
			int w = font.width(hoveredDescription);
			graphics.fill(2, height - 14, w + 8, height - 2, 0xC0000000);
			graphics.fill(2, height - 14, 3, height - 2, 0xFF000000 | Theme.accent(0));
			graphics.text(font, hoveredDescription, 6, height - 12, Theme.TEXT, true);
		}
	}

	private void drawPanel(GuiGraphicsExtractor graphics, Panel panel, int mouseX, int mouseY) {
		int x = panel.state.x;
		int y = panel.state.y;

		boolean kitty = Theme.kitty();
		if (kitty) {
			// Cat ears poking up over the header
			for (int ear : new int[] {x + 5, x + PANEL_WIDTH - 15}) {
				for (int row = 0; row < 5; row++) {
					int half = row + 1;
					graphics.fill(ear + 5 - half, y - 5 + row, ear + 5 + half, y - 4 + row, 0xFF000000 | Theme.accent(y / 4));
					if (row >= 2) {
						graphics.fill(ear + 5 - half + 2, y - 5 + row, ear + 5 + half - 2, y - 4 + row, 0xFFFFD6EA);
					}
				}
			}
		}
		// Header: solid accent, title left, module count right
		graphics.fill(x, y, x + PANEL_WIDTH, y + HEADER, 0xFF000000 | Theme.accent(y / 4));
		graphics.text(font, panel.category.title, x + 4, y + 4, kitty ? 0xFF3A2048 : Theme.TEXT, !kitty);
		String toggle = panel.state.collapsed ? "+" : "-";
		graphics.text(font, toggle, x + PANEL_WIDTH - 4 - font.width(toggle), y + 4, kitty ? 0xFF3A2048 : Theme.TEXT, !kitty);
		y += HEADER;
		if (panel.state.collapsed) {
			return;
		}

		for (Module module : panel.modules) {
			boolean hovered = inside(mouseX, mouseY, x, y, PANEL_WIDTH, ROW);
			graphics.fill(x, y, x + PANEL_WIDTH, y + ROW, kitty ? 0xE02A1E30 : Theme.PANEL_BG);
			if (module.isEnabled()) {
				if (kitty) {
					// A soft pastel wash and a paw print instead of a solid bar
					graphics.fill(x + 1, y, x + PANEL_WIDTH - 1, y + ROW - 1, Theme.argb(0x38, Theme.accent(y / 4)));
					if (module.settings().isEmpty()) {
						drawPaw(graphics, x + PANEL_WIDTH - 10, y + 3, 0xFF000000 | Theme.accent(y / 4));
					}
				} else {
					graphics.fill(x + 1, y, x + PANEL_WIDTH - 1, y + ROW - 1, Theme.argb(0xC8, Theme.accent(y / 4)));
				}
			}
			if (hovered) {
				graphics.fill(x, y, x + PANEL_WIDTH, y + ROW, Theme.HOVER);
				hoveredDescription = module.description();
			}
			graphics.text(font, module.name(), x + 4, y + 3, module.isEnabled() ? Theme.TEXT : Theme.TEXT_DIM, true);
			if (!module.settings().isEmpty()) {
				String dots = panel.expanded.contains(module) ? "v" : "...";
				graphics.text(font, dots, x + PANEL_WIDTH - 4 - font.width(dots), y + 3, Theme.TEXT_DIM, true);
			}
			y += ROW;

			if (panel.expanded.contains(module)) {
				for (Setting setting : module.settings()) {
					drawSetting(graphics, setting, x, y, mouseX, mouseY);
					y += ROW;
					if (setting == openColor) {
						drawPicker(graphics, openColor, x, y);
						y += PICKER_H;
					}
				}
			}
		}
		// Bottom edge in the accent color
		graphics.fill(x, y, x + PANEL_WIDTH, y + 1, 0xFF000000 | Theme.accent(y / 4));
	}

	private void drawSetting(GuiGraphicsExtractor graphics, Setting setting, int x, int y, int mouseX, int mouseY) {
		int accent = Theme.accent(y / 4);
		graphics.fill(x, y, x + PANEL_WIDTH, y + ROW, Theme.kitty() ? 0xE0221828 : Theme.SETTING_BG);
		graphics.fill(x + 2, y, x + 3, y + ROW, Theme.argb(0xA0, accent));
		if (inside(mouseX, mouseY, x, y, PANEL_WIDTH, ROW)) {
			graphics.fill(x, y, x + PANEL_WIDTH, y + ROW, Theme.HOVER);
			hoveredDescription = setting.description();
		}

		int textX = x + 7;
		int right = x + PANEL_WIDTH - 4;
		switch (setting) {
			case Setting.Bool bool -> {
				graphics.text(font, bool.name(), textX, y + 3, Theme.TEXT, true);
				int box = right - 8;
				if (Theme.kitty()) {
					if (bool.getter().get()) {
						drawPaw(graphics, box + 1, y + 3, 0xFF000000 | accent);
					} else {
						graphics.outline(box, y + 3, 8, 8, 0xFF6A5070);
					}
				} else {
					graphics.outline(box, y + 3, 8, 8, 0xFF606068);
					if (bool.getter().get()) {
						graphics.fill(box + 2, y + 5, box + 6, y + 9, 0xFF000000 | accent);
					}
				}
			}
			case Setting.Choice<?> choice -> {
				graphics.text(font, choice.name(), textX, y + 3, Theme.TEXT, true);
				String value = choice.valueLabel();
				graphics.text(font, value, right - font.width(value), y + 3, Theme.TEXT_DIM, true);
			}
			case Setting.ColorPick color -> {
				graphics.text(font, color.name(), textX, y + 3, Theme.TEXT, true);
				int rgb = color.getter().getAsInt();
				graphics.fill(right - 12, y + 3, right, y + 11, 0xFF000000 | rgb);
				graphics.outline(right - 12, y + 3, 12, 8, color == openColor ? 0xFFFFFFFF : 0xFF606068);
				String hex = String.format("#%06X", rgb & 0xFFFFFF);
				graphics.text(font, hex, right - 15 - font.width(hex), y + 3, Theme.TEXT_DIM, true);
			}
			case Setting.Number number -> {
				int barLeft = x + 5;
				int barWidth = PANEL_WIDTH - 9;
				graphics.fill(barLeft, y + 1, barLeft + (int) (barWidth * number.fraction()), y + ROW - 1, Theme.argb(0x90, accent));
				graphics.text(font, number.name(), textX, y + 3, Theme.TEXT, true);
				String value = number.format().apply(number.getter().getAsDouble());
				graphics.text(font, value, right - font.width(value), y + 3, Theme.TEXT, true);
			}
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		int mouseX = (int) event.x();
		int mouseY = (int) event.y();
		boolean right = event.button() == 1;

		// Topmost panel first (last drawn)
		for (int i = panels.size() - 1; i >= 0; i--) {
			Panel panel = panels.get(i);
			int x = panel.state.x;
			int y = panel.state.y;

			if (inside(mouseX, mouseY, x, y, PANEL_WIDTH, HEADER)) {
				if (right) {
					panel.state.collapsed = !panel.state.collapsed;
				} else {
					dragging = panel;
					dragOffsetX = mouseX - x;
					dragOffsetY = mouseY - y;
				}
				bringToFront(panel);
				return true;
			}
			if (panel.state.collapsed) {
				continue;
			}

			y += HEADER;
			for (Module module : panel.modules) {
				if (inside(mouseX, mouseY, x, y, PANEL_WIDTH, ROW)) {
					if (right && !module.settings().isEmpty()) {
						if (!panel.expanded.remove(module)) {
							panel.expanded.add(module);
						}
					} else if (!right && module.isToggleable()) {
						module.toggle();
					}
					bringToFront(panel);
					return true;
				}
				y += ROW;
				if (!panel.expanded.contains(module)) {
					continue;
				}
				for (Setting setting : module.settings()) {
					if (inside(mouseX, mouseY, x, y, PANEL_WIDTH, ROW)) {
						clickSetting(setting, x, mouseX, right);
						bringToFront(panel);
						return true;
					}
					y += ROW;
					if (setting == openColor) {
						if (inside(mouseX, mouseY, x, y, PANEL_WIDTH, PICKER_H)) {
							pressPicker(x, y, mouseX, mouseY);
							bringToFront(panel);
							return true;
						}
						y += PICKER_H;
					}
				}
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	private void clickSetting(Setting setting, int panelX, int mouseX, boolean right) {
		switch (setting) {
			case Setting.Bool bool -> bool.toggle();
			case Setting.Choice<?> choice -> choice.cycle(right ? -1 : 1);
			case Setting.ColorPick color -> {
				openColor = openColor == color ? null : color;
				if (openColor != null) {
					pickerHue = hsv(color.getter().getAsInt())[0];
				}
			}
			case Setting.Number number -> {
				slider = number;
				sliderX = panelX + 5;
				number.setFraction((mouseX - sliderX) / (double) (PANEL_WIDTH - 9));
			}
		}
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (pickMode != PickMode.NONE) {
			dragPicker((int) event.x(), (int) event.y());
			return true;
		}
		if (dragging != null) {
			dragging.state.x = Mth.clamp((int) event.x() - dragOffsetX, 0, width - PANEL_WIDTH);
			dragging.state.y = Mth.clamp((int) event.y() - dragOffsetY, top(), height - HEADER);
			return true;
		}
		if (slider != null) {
			slider.setFraction((event.x() - sliderX) / (PANEL_WIDTH - 9));
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		dragging = null;
		slider = null;
		pickMode = PickMode.NONE;
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		for (Panel panel : panels) {
			panel.state.y += (int) (scrollY * 12);
		}
		return true;
	}

	/** Saturation / brightness square for the current hue, with the hue bar to its right. */
	private void drawPicker(GuiGraphicsExtractor graphics, Setting.ColorPick color, int x, int y) {
		graphics.fill(x, y, x + PANEL_WIDTH, y + PICKER_H, Theme.kitty() ? 0xE0221828 : Theme.SETTING_BG);
		int sx = x + 6;
		int sy = y + 4;
		for (int col = 0; col < SQUARE_W; col += 2) {
			int top = 0xFF000000 | Mth.hsvToRgb(pickerHue, col / (float) SQUARE_W, 1F);
			graphics.fillGradient(sx + col, sy, sx + col + 2, sy + SQUARE_H, top, 0xFF000000);
		}
		graphics.outline(sx - 1, sy - 1, SQUARE_W + 2, SQUARE_H + 2, 0xFF404048);
		int hx = sx + SQUARE_W + 5;
		for (int row = 0; row < SQUARE_H; row++) {
			graphics.fill(hx, sy + row, hx + 9, sy + row + 1, 0xFF000000 | Mth.hsvToRgb(row / (float) SQUARE_H, 1F, 1F));
		}
		graphics.outline(hx - 1, sy - 1, 11, SQUARE_H + 2, 0xFF404048);

		float[] current = hsv(color.getter().getAsInt());
		int mx = sx + (int) (current[1] * (SQUARE_W - 1));
		int my = sy + (int) ((1F - current[2]) * (SQUARE_H - 1));
		graphics.outline(mx - 2, my - 2, 5, 5, 0xFFFFFFFF);
		graphics.outline(mx - 1, my - 1, 3, 3, 0xFF000000);
		int hy = sy + (int) (pickerHue * (SQUARE_H - 1));
		graphics.fill(hx - 2, hy, hx + 11, hy + 1, 0xFFFFFFFF);
	}

	private void pressPicker(int x, int y, int mouseX, int mouseY) {
		pickerX = x + 6;
		pickerY = y + 4;
		pickMode = mouseX >= pickerX + SQUARE_W + 3 ? PickMode.HUE : PickMode.SQUARE;
		dragPicker(mouseX, mouseY);
	}

	private void dragPicker(int mouseX, int mouseY) {
		if (openColor == null) {
			return;
		}
		float[] current = hsv(openColor.getter().getAsInt());
		float s = current[1];
		float v = current[2];
		if (pickMode == PickMode.HUE) {
			pickerHue = Mth.clamp((mouseY - pickerY) / (float) (SQUARE_H - 1), 0F, 0.999F);
		} else {
			s = Mth.clamp((mouseX - pickerX) / (float) (SQUARE_W - 1), 0F, 1F);
			v = 1F - Mth.clamp((mouseY - pickerY) / (float) (SQUARE_H - 1), 0F, 1F);
		}
		openColor.setter().accept(Mth.hsvToRgb(pickerHue, s, v) & 0xFFFFFF);
	}

	/** RGB to {hue, saturation, value}, each 0..1. */
	private static float[] hsv(int rgb) {
		float r = (rgb >> 16 & 0xFF) / 255F;
		float g = (rgb >> 8 & 0xFF) / 255F;
		float b = (rgb & 0xFF) / 255F;
		float max = Math.max(r, Math.max(g, b));
		float min = Math.min(r, Math.min(g, b));
		float delta = max - min;
		float hue = 0;
		if (delta > 0) {
			if (max == r) {
				hue = ((g - b) / delta) % 6F;
			} else if (max == g) {
				hue = (b - r) / delta + 2F;
			} else {
				hue = (r - g) / delta + 4F;
			}
			hue /= 6F;
			if (hue < 0) {
				hue += 1F;
			}
		}
		return new float[] {hue, max == 0 ? 0 : delta / max, max};
	}

	/** A 7x7 paw print: four toe beans and a pad. */
	private static void drawPaw(GuiGraphicsExtractor graphics, int x, int y, int color) {
		graphics.fill(x, y + 1, x + 1, y + 3, color);
		graphics.fill(x + 2, y, x + 3, y + 2, color);
		graphics.fill(x + 4, y, x + 5, y + 2, color);
		graphics.fill(x + 6, y + 1, x + 7, y + 3, color);
		graphics.fill(x + 1, y + 4, x + 6, y + 7, color);
		graphics.fill(x + 2, y + 3, x + 5, y + 4, color);
	}

	/** Highest a panel header can sit: just under the watermark when it's shown. */
	private static int top() {
		return ClientHud.watermarkHeight() + 4;
	}

	private void bringToFront(Panel panel) {
		panels.remove(panel);
		panels.add(panel);
	}

	private static boolean inside(int mouseX, int mouseY, int x, int y, int w, int h) {
		return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
	}

	@Override
	public void onClose() {
		KittyConfig.save();
		super.onClose();
	}
}
