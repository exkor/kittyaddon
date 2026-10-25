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
	private String hoveredDescription;

	public ClickGui() {
		super(Component.literal("KittyAddon"));
		int x = 10;
		for (Module.Category category : Module.Category.values()) {
			List<Module> modules = Modules.ALL.stream().filter(m -> m.category() == category).toList();
			PanelState state = KittyConfig.get().panels.computeIfAbsent(category.name(), name -> new PanelState(0, top()));
			// First open: lay panels out left to right
			if (state.x == 0) {
				state.x = x;
			}
			// Keep headers clear of the watermark (older configs put them at y=10)
			state.y = Math.max(state.y, top());
			panels.add(new Panel(category, modules, state));
			x += PANEL_WIDTH + GAP;
		}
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
				}
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	private void clickSetting(Setting setting, int panelX, int mouseX, boolean right) {
		switch (setting) {
			case Setting.Bool bool -> bool.toggle();
			case Setting.Choice<?> choice -> choice.cycle(right ? -1 : 1);
			case Setting.Number number -> {
				slider = number;
				sliderX = panelX + 5;
				number.setFraction((mouseX - sliderX) / (double) (PANEL_WIDTH - 9));
			}
		}
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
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
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		for (Panel panel : panels) {
			panel.state.y += (int) (scrollY * 12);
		}
		return true;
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
