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
		if (config.kittyTheme) {
			// Pastel pink drifting to lavender and back
			float t = (Mth.sin(Util.getMillis() / 900F + offset * 0.08F) + 1F) / 2F;
			return lerp(0xFF8FC4, 0xC9A7F5, t);
		}
		if (config.accent != KittyConfig.Accent.RAINBOW) {
			return config.accent.rgb;
		}
		float period = Math.max(config.rainbowSeconds, 0.5F) * 1000F;
		float hue = ((Util.getMillis() % (long) period) / period + offset * 0.012F) % 1F;
		return Mth.hsvToRgb(hue, 0.65F, 1F);
	}

	public static boolean kitty() {
		return KittyConfig.get().kittyTheme;
	}

	private static int lerp(int from, int to, float t) {
		int r = (int) Mth.lerp(t, from >> 16 & 0xFF, to >> 16 & 0xFF);
		int g = (int) Mth.lerp(t, from >> 8 & 0xFF, to >> 8 & 0xFF);
		int b = (int) Mth.lerp(t, from & 0xFF, to & 0xFF);
		return r << 16 | g << 8 | b;
	}

	public static int argb(int alpha, int rgb) {
		return alpha << 24 | rgb & 0xFFFFFF;
	}
}
