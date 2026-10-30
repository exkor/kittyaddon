package com.exkor.kittyaddon.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;

/**
 * A saturation / brightness square with a hue bar to its right, for one {@link Setting.ColorPick} at a time.
 * Shared by both menu styles: they draw it under the color row and forward presses and drags to it.
 */
final class ColorPicker {
	static final int HEIGHT = 58;
	private static final int SQUARE_H = 50;

	private Setting.ColorPick open;
	private float hue;
	private enum Mode { NONE, SQUARE, HUE }
	private Mode mode = Mode.NONE;
	private int squareX;
	private int squareY;
	private int squareW;

	/** Opens the picker for this setting, or closes it if it's already open. */
	void toggle(Setting.ColorPick color) {
		open = open == color ? null : color;
		if (open != null) {
			hue = hsv(color.getter().getAsInt())[0];
		}
	}

	boolean isOpen(Setting setting) {
		return open != null && open == setting;
	}

	/** Draws the picker in a {@code width} x {@link #HEIGHT} box at x, y. */
	void draw(GuiGraphicsExtractor graphics, int x, int y, int width, int background) {
		graphics.fill(x, y, x + width, y + HEIGHT, background);
		int sx = x + 6;
		int sy = y + 4;
		int sw = width - 26;
		for (int col = 0; col < sw; col += 2) {
			int top = 0xFF000000 | Mth.hsvToRgb(hue, col / (float) sw, 1F);
			graphics.fillGradient(sx + col, sy, sx + Math.min(col + 2, sw), sy + SQUARE_H, top, 0xFF000000);
		}
		graphics.outline(sx - 1, sy - 1, sw + 2, SQUARE_H + 2, 0xFF404048);
		int hx = sx + sw + 5;
		for (int row = 0; row < SQUARE_H; row++) {
			graphics.fill(hx, sy + row, hx + 9, sy + row + 1, 0xFF000000 | Mth.hsvToRgb(row / (float) SQUARE_H, 1F, 1F));
		}
		graphics.outline(hx - 1, sy - 1, 11, SQUARE_H + 2, 0xFF404048);

		float[] current = hsv(open.getter().getAsInt());
		int mx = sx + (int) (current[1] * (sw - 1));
		int my = sy + (int) ((1F - current[2]) * (SQUARE_H - 1));
		graphics.outline(mx - 2, my - 2, 5, 5, 0xFFFFFFFF);
		graphics.outline(mx - 1, my - 1, 3, 3, 0xFF000000);
		int hy = sy + (int) (hue * (SQUARE_H - 1));
		graphics.fill(hx - 2, hy, hx + 11, hy + 1, 0xFFFFFFFF);
	}

	/** A press inside the picker drawn at x, y with this width: starts dragging the square or the hue bar. */
	void press(int x, int y, int width, int mouseX, int mouseY) {
		squareX = x + 6;
		squareY = y + 4;
		squareW = width - 26;
		mode = mouseX >= squareX + squareW + 3 ? Mode.HUE : Mode.SQUARE;
		drag(mouseX, mouseY);
	}

	/** True while a drag started in the picker is going on. */
	boolean drag(int mouseX, int mouseY) {
		if (open == null || mode == Mode.NONE) {
			return false;
		}
		float[] current = hsv(open.getter().getAsInt());
		float s = current[1];
		float v = current[2];
		if (mode == Mode.HUE) {
			hue = Mth.clamp((mouseY - squareY) / (float) (SQUARE_H - 1), 0F, 0.999F);
		} else {
			s = Mth.clamp((mouseX - squareX) / (float) (squareW - 1), 0F, 1F);
			v = 1F - Mth.clamp((mouseY - squareY) / (float) (SQUARE_H - 1), 0F, 1F);
		}
		open.setter().accept(Mth.hsvToRgb(hue, s, v) & 0xFFFFFF);
		return true;
	}

	void release() {
		mode = Mode.NONE;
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
}
