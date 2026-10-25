package com.exkor.kittyaddon.animation;

import net.minecraft.util.Mth;
import net.minecraft.util.Util;

/** Camera shake for big drops, applied to the world view by GameRendererMixin. Decays over its duration. */
public final class ScreenShake {
	private static float intensity;
	private static long startMs;
	private static long durationMs;

	private ScreenShake() {
	}

	/** @param strength degrees of roll at the start; position jitter scales with it */
	public static void trigger(float strength, long duration) {
		// Don't let a small shake cut a bigger one short
		if (current() > strength) {
			return;
		}
		intensity = strength;
		startMs = Util.getMillis();
		durationMs = duration;
	}

	/** Current strength, easing out to 0. */
	public static float current() {
		long t = Util.getMillis() - startMs;
		if (durationMs <= 0 || t >= durationMs) {
			return 0F;
		}
		float left = 1F - t / (float) durationMs;
		return intensity * left * left;
	}

	/** Roll in degrees: a few sine waves at odd frequencies so it reads as noise rather than a wobble. */
	public static float roll() {
		float t = Util.getMillis() / 1000F;
		return current() * (Mth.sin(t * 47F) * 0.6F + Mth.sin(t * 83F + 1.3F) * 0.4F);
	}

	public static float offsetX() {
		float t = Util.getMillis() / 1000F;
		return current() * 0.012F * (Mth.sin(t * 59F + 0.7F) + Mth.sin(t * 101F) * 0.5F);
	}

	public static float offsetY() {
		float t = Util.getMillis() / 1000F;
		return current() * 0.012F * (Mth.sin(t * 67F + 2.1F) + Mth.sin(t * 113F + 0.4F) * 0.5F);
	}
}
