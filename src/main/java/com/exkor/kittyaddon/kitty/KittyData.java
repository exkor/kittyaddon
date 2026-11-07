package com.exkor.kittyaddon.kitty;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import com.exkor.kittyaddon.KittyAddon;
import com.exkor.kittyaddon.animation.DropTier;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Everything the cat remembers between sessions, saved to config/kittyaddon/kitty.json: its name, XP (levels
 * unlock coats and hats), how full it is, a few stats for its card, and the hats unlocked by special drops.
 */
public final class KittyData {
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("kittyaddon").resolve("kitty.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	public static final int MAX_LEVEL = 20;

	public String name = "Kitty";
	public long xp;
	/** 0 (starving, very dramatic) to 100 (full). */
	public float hunger = 80;
	public int petted;
	public int celebrated;
	public long adoptedMs = System.currentTimeMillis();
	/** The rarest drop it's celebrated with you. */
	public String luckiestItem;
	public String luckiestTier;
	public String luckiestOdds;
	public Set<String> unlocked = new HashSet<>();
	// Milestones that unlock coats early
	public int bossesKilled;
	public int rareCatches;
	public int diamondTrophies;
	public int dungeonRuns;
	public boolean rngesus;
	/** Gifts it's brought you, by name. */
	public Map<String, Integer> gifts = new LinkedHashMap<>();

	private static KittyData instance = new KittyData();

	public static KittyData get() {
		return instance;
	}

	/** Total XP needed to reach a level: 0 for level 1, 100 for 2, 300 for 3, ... 19,000 for 20. */
	public static long xpFor(int level) {
		return 50L * (level - 1) * level;
	}

	public int level() {
		int level = 1;
		while (level < MAX_LEVEL && xp >= xpFor(level + 1)) {
			level++;
		}
		return level;
	}

	/** Progress from this level to the next, 0..1 (1 at max level). */
	public float progress() {
		int level = level();
		if (level >= MAX_LEVEL) {
			return 1F;
		}
		return (xp - xpFor(level)) / (float) (xpFor(level + 1) - xpFor(level));
	}

	public boolean hasCoat(KittySprite.Coat coat) {
		return coat.seasonal() ? unlocked.contains("COAT_" + coat.name()) : level() >= coat.level || milestoneDone(coat);
	}

	/** The milestone that unlocks a coat before its level, or {@code null} for the starter coats. */
	public static String milestone(KittySprite.Coat coat) {
		return switch (coat) {
			case TABBY -> "Kill 25 slayer bosses";
			case CALICO -> "Catch 25 rare sea creatures";
			case TUXEDO -> "Finish 50 dungeon runs";
			case SIAMESE -> "Catch a Diamond trophy fish";
			case RAINBOW -> "Get an RNGesus drop";
			case PUMPKIN -> "Play during the Spooky Festival";
			case FROST -> "Play during the Season of Jerry";
			default -> null;
		};
	}

	/** Progress toward a coat's milestone, like "12/25", or {@code null}. */
	public String milestoneProgress(KittySprite.Coat coat) {
		return switch (coat) {
			case TABBY -> Math.min(bossesKilled, 25) + "/25";
			case CALICO -> Math.min(rareCatches, 25) + "/25";
			case TUXEDO -> Math.min(dungeonRuns, 50) + "/50";
			case SIAMESE -> Math.min(diamondTrophies, 1) + "/1";
			case RAINBOW -> (rngesus ? 1 : 0) + "/1";
			default -> null;
		};
	}

	public boolean milestoneDone(KittySprite.Coat coat) {
		return switch (coat) {
			case TABBY -> bossesKilled >= 25;
			case CALICO -> rareCatches >= 25;
			case TUXEDO -> dungeonRuns >= 50;
			case SIAMESE -> diamondTrophies >= 1;
			case RAINBOW -> rngesus;
			default -> false;
		};
	}

	public int giftCount() {
		return gifts.values().stream().mapToInt(Integer::intValue).sum();
	}

	public boolean hasAccessory(KittySprite.Accessory accessory) {
		return switch (accessory) {
			case NONE -> true;
			case CROWN, NECRON_HELMET, SANTA_HAT -> unlocked.contains(accessory.name());
			default -> level() >= accessory.level();
		};
	}

	/** Remembers the drop if it's the rarest one so far. */
	public void celebrate(DropTier tier, String item, String odds) {
		celebrated++;
		if (item != null && (luckiestTier == null || tier.ordinal() >= DropTier.valueOf(luckiestTier).ordinal())) {
			luckiestItem = item;
			luckiestTier = tier.name();
			luckiestOdds = odds;
		}
	}

	public static void load() {
		if (!Files.exists(FILE)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(FILE)) {
			KittyData loaded = GSON.fromJson(reader, KittyData.class);
			if (loaded != null) {
				instance = loaded;
			}
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Couldn't read {}", FILE, e);
		}
		if (instance.unlocked == null) {
			instance.unlocked = new HashSet<>();
		}
		if (instance.gifts == null) {
			instance.gifts = new LinkedHashMap<>();
		}
		if (instance.name == null || instance.name.isBlank()) {
			instance.name = "Kitty";
		}
	}

	public static void save() {
		try {
			Files.createDirectories(FILE.getParent());
			try (Writer writer = Files.newBufferedWriter(FILE)) {
				GSON.toJson(instance, writer);
			}
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Couldn't save {}", FILE, e);
		}
	}
}
