package com.exkor.kittyaddon.kitty;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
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
		return level() >= coat.level;
	}

	public boolean hasAccessory(KittySprite.Accessory accessory) {
		return switch (accessory) {
			case NONE -> true;
			case CROWN, NECRON_HELMET -> unlocked.contains(accessory.name());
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
