package com.exkor.kittyaddon.gui;

import com.exkor.kittyaddon.config.KittyConfig;

import net.minecraft.util.Mth;
import net.minecraft.util.Util;

/** Accent colors for the click GUI and HUD, including the scrolling rainbow. */
public final class Theme {
	public static final int PANEL_BG = 0xD0141418;
	public static final int SETTING_BG = 0xD00C0C0F;
	public static final int HOVER = 0x22FFFFFF;
	public static final int TEXT = 0xFFFFFFFF;
	public static final int TEXT_DIM = 0xFFA8A8B0;

	private Theme() {
	}

	/**
	 * Accent RGB. With rainbow, {@code offset} shifts the hue so stacked rows form a gradient, the way
	 * colorsync clients do it.
	 */
	public static int accent(int offset) {
		KittyConfig config = KittyConfig.get();
		if (config.accent != KittyConfig.Accent.RAINBOW) {
			return config.accent.rgb;
		}
		float period = Math.max(config.rainbowSeconds, 0.5F) * 1000F;
		float hue = ((Util.getMillis() % (long) period) / period + offset * 0.012F) % 1F;
		return Mth.hsvToRgb(hue, 0.65F, 1F);
	}

	public static int argb(int alpha, int rgb) {
		return alpha << 24 | rgb & 0xFFFFFF;
	}
}
