package com.exkor.kittyaddon.animation;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.kitty.KittySounds;

import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvents;

/** How hyped the animation gets, keyed off the prefix of Hypixel's drop message. */
public enum DropTier {
	RARE("RARE DROP!", 0xFFAA00, 3000, 24, false, 1, 0, 0F),
	VERY_RARE("VERY RARE DROP!", 0x5555FF, 3600, 40, false, 1, 35, 0.8F),
	CRAZY_RARE("CRAZY RARE DROP!", 0xFF55FF, 4500, 70, true, 2, 80, 1.6F),
	RNGESUS("PRAY TO RNGESUS!", 0xFF5555, 5500, 120, true, 3, 160, 3F);

	public final String title;
	public final int color;
	public final long durationMs;
	public final int particles;
	public final boolean flash;
	/** Shockwave rings expanding from the item icon. */
	public final int rings;
	/** Confetti pieces raining from the top of the screen. */
	public final int confetti;
	/** Camera shake strength (degrees of roll), 0 for none. */
	public final float shake;

	DropTier(String title, int color, long durationMs, int particles, boolean flash, int rings,
			int confetti, float shake) {
		this.title = title;
		this.color = color;
		this.durationMs = durationMs;
		this.particles = particles;
		this.flash = flash;
		this.rings = rings;
		this.confetti = confetti;
		this.shake = shake;
	}

	public static DropTier fromChance(double percent) {
		if (percent >= 1) {
			return RARE;
		} else if (percent >= 0.1) {
			return VERY_RARE;
		} else if (percent >= 0.01) {
			return CRAZY_RARE;
		}
		return RNGESUS;
	}

	/**
	 * Tier for a Rare Crop by its per-crop chance. Farmers break crops ~100x faster than they kill mobs, so by
	 * default a 1 in 18,000 crop drop is about as exciting as a 1 in 180 mob drop (the multiplier is configurable).
	 * Ray of Helios (1 in 500M) is still RNGesus.
	 */
	public static DropTier fromCropChance(double percent) {
		return fromChance(percent * KittyConfig.get().cropMultiplier);
	}

	/**
	 * Tier for dungeon chest loot by Catacombs RNG meter score, which Hypixel scales with rarity:
	 * >=500k RNGesus (Necron Dye, M7 fish), >=100k crazy rare (Necron's Handle, Dark Claymore), >=10k very rare.
	 */
	public static DropTier fromMeterScore(long score) {
		if (score >= 500_000) {
			return RNGESUS;
		} else if (score >= 100_000) {
			return CRAZY_RARE;
		} else if (score >= 10_000) {
			return VERY_RARE;
		}
		return RARE;
	}

	public static DropTier fromPrefix(String prefix) {
		return switch (prefix) {
			case "VERY RARE" -> VERY_RARE;
			case "CRAZY RARE" -> CRAZY_RARE;
			case "INSANE", "PRAY TO RNGESUS" -> RNGESUS;
			default -> RARE;
		};
	}

	public SoundInstance[] sounds() {
		if (KittySounds.enabled()) {
			return KittySounds.forTier(this);
		}
		return switch (this) {
			case RARE -> new SoundInstance[] {SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.6F)};
			case VERY_RARE -> new SoundInstance[] {SimpleSoundInstance.forUI(SoundEvents.PLAYER_LEVELUP, 1.3F)};
			case CRAZY_RARE -> new SoundInstance[] {SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0F)};
			case RNGESUS -> new SoundInstance[] {
					SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.8F),
					SimpleSoundInstance.forUI(SoundEvents.TOTEM_USE, 1.2F, 0.6F)
			};
		};
	}
}
