package com.exkor.kittyaddon.render;

import com.exkor.kittyaddon.config.KittyConfig;

import net.minecraft.util.Mth;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;

/**
 * Client-side environment tweaks, applied by mixins: sky and fog tints, fullbright, a weather override and a
 * fixed time of day. Only what you see changes; the server and everyone else are unaffected.
 */
public final class Environment {
	public enum Weather { CLEAR, RAIN, THUNDER }

	private Environment() {
	}

	/** Sky color (0..1 RGB) blended toward the sky tint. */
	public static Vector3fc skyColor(Vector3fc color) {
		KittyConfig config = KittyConfig.get();
		if (!config.environment || !config.skyTint) {
			return color;
		}
		int tint = Cosmetics.color(config.skyRainbow, config.skyColor, net.minecraft.util.Util.getMillis(), 0);
		float t = config.tintStrength;
		return new Vector3f(Mth.lerp(t, color.x(), (tint >> 16 & 0xFF) / 255F),
				Mth.lerp(t, color.y(), (tint >> 8 & 0xFF) / 255F),
				Mth.lerp(t, color.z(), (tint & 0xFF) / 255F));
	}

	/** Fog color (0..1 RGBA) blended toward the fog tint. */
	public static void fogColor(Vector4f color) {
		KittyConfig config = KittyConfig.get();
		if (!config.environment || !config.fogTint) {
			return;
		}
		int tint = config.fogColor;
		float t = config.tintStrength;
		color.x = Mth.lerp(t, color.x, (tint >> 16 & 0xFF) / 255F);
		color.y = Mth.lerp(t, color.y, (tint >> 8 & 0xFF) / 255F);
		color.z = Mth.lerp(t, color.z, (tint & 0xFF) / 255F);
	}

	public static boolean fullbright() {
		return KittyConfig.get().fullbright;
	}

	/** Rain level to show, or -1 to leave it alone. */
	public static float rainLevel() {
		KittyConfig config = KittyConfig.get();
		if (!config.weatherOverride || config.weather == null) {
			return -1;
		}
		return config.weather == Weather.CLEAR ? 0F : 1F;
	}

	public static float thunderLevel() {
		KittyConfig config = KittyConfig.get();
		if (!config.weatherOverride || config.weather == null) {
			return -1;
		}
		return config.weather == Weather.THUNDER ? 1F : 0F;
	}

	/** The overworld's clock instance (weakly held, it's replaced when you change worlds). */
	private static java.lang.ref.WeakReference<Object> overworldClock = new java.lang.ref.WeakReference<>(null);

	public static void markOverworldClock(Object clock) {
		if (overworldClock.get() != clock) {
			overworldClock = new java.lang.ref.WeakReference<>(clock);
		}
	}

	public static boolean isOverworldClock(Object clock) {
		return overworldClock.get() == clock;
	}

	/** The overworld clock with the time of day swapped for the chosen one (days, and so moon phases, are kept). */
	public static long clockTicks(long ticks) {
		KittyConfig config = KittyConfig.get();
		if (!config.timeChanger) {
			return ticks;
		}
		return ticks - Math.floorMod(ticks, 24000L) + Mth.clamp(config.timeOfDay, 0, 23999);
	}

	/** Minecraft time to a clock: 0 is 6:00, 6000 is noon. */
	public static String clockLabel(double ticks) {
		int minutes = (int) ((ticks / 1000.0 + 6) * 60) % (24 * 60);
		return String.format(java.util.Locale.ROOT, "%d:%02d", minutes / 60, minutes % 60);
	}

	private static int blend(int from, int to, float t) {
		int r = (int) Mth.lerp(t, from >> 16 & 0xFF, to >> 16 & 0xFF);
		int g = (int) Mth.lerp(t, from >> 8 & 0xFF, to >> 8 & 0xFF);
		int b = (int) Mth.lerp(t, from & 0xFF, to & 0xFF);
		return r << 16 | g << 8 | b;
	}
}
