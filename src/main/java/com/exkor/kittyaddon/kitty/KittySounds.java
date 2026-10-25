package com.exkor.kittyaddon.kitty;

import com.exkor.kittyaddon.animation.DropTier;
import com.exkor.kittyaddon.config.KittyConfig;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.animal.feline.CatSoundVariant.CatSoundSet;
import net.minecraft.world.entity.animal.feline.CatSoundVariants;

/**
 * The kitty sound pack: meows, purrs and yowls in place of the drop and case opening sounds when it's turned on.
 * A rare drop is a kitten's mrrp, very rare a meow, crazy rare a purreow, and RNGesus a dramatic stray-cat yowl.
 */
public final class KittySounds {
	/** Case opening moments that get a cat sound. */
	public enum Cue { CASE_APPEAR, KEY_IN, LID_OPEN, TICK, LAND, GOLD_PASS, GOLD_REVEAL }

	private KittySounds() {
	}

	public static boolean enabled() {
		return KittyConfig.get().kittySounds;
	}

	private static CatSoundSet adult() {
		return SoundEvents.CAT_SOUNDS.get(CatSoundVariants.SoundSet.CLASSIC).adultSounds();
	}

	private static CatSoundSet kitten() {
		return SoundEvents.CAT_SOUNDS.get(CatSoundVariants.SoundSet.CLASSIC).babySounds();
	}

	private static SoundInstance ui(Holder<SoundEvent> sound, float pitch, float volume) {
		return SimpleSoundInstance.forUI(sound.value(), pitch, volume);
	}

	public static SoundInstance[] forTier(DropTier tier) {
		return switch (tier) {
			case RARE -> new SoundInstance[] {ui(kitten().ambientSound(), 1.3F, 0.8F)};
			case VERY_RARE -> new SoundInstance[] {ui(adult().ambientSound(), 1.1F, 0.9F), ui(kitten().purrSound(), 1.0F, 0.6F)};
			case CRAZY_RARE -> new SoundInstance[] {ui(adult().purreowSound(), 1.0F, 1.0F), ui(kitten().ambientSound(), 1.5F, 0.6F)};
			case RNGESUS -> new SoundInstance[] {
					ui(adult().strayAmbientSound(), 0.8F, 1.0F),
					ui(adult().purreowSound(), 0.7F, 0.8F),
					SimpleSoundInstance.forUI(SoundEvents.TOTEM_USE, 1.4F, 0.35F)
			};
		};
	}

	/** Plays the cat version of a case opening moment ({@code speed} pitches up the reel ticks). */
	public static void play(Cue cue, float speed) {
		if (!KittyConfig.get().sounds) {
			return;
		}
		SoundInstance sound = switch (cue) {
			case CASE_APPEAR -> ui(kitten().begForFoodSound(), 1.2F, 0.5F);
			case KEY_IN -> ui(kitten().purrSound(), 1.3F, 0.7F);
			case LID_OPEN -> ui(adult().ambientSound(), 1.2F, 0.7F);
			// Soft little paw taps as the cards go by
			case TICK -> ui(kitten().eatSound(), 1.6F + Math.min(speed / 40F, 0.4F), 0.18F);
			case LAND -> ui(kitten().purreowSound(), 1.2F, 0.8F);
			case GOLD_PASS -> ui(kitten().ambientSound(), 2.0F, 0.35F);
			case GOLD_REVEAL -> ui(adult().strayAmbientSound(), 0.9F, 0.9F);
		};
		Minecraft.getInstance().getSoundManager().play(sound);
	}
}
