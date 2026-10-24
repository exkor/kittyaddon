package com.exkor.kittyaddon.config;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

import com.exkor.kittyaddon.KittyAddon;
import com.exkor.kittyaddon.animation.DropTier;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.loader.api.FabricLoader;

/** Settings, saved to config/kittyaddon.json. Edited in game with /kittyaddon config. */
public final class KittyConfig {
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("kittyaddon.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static KittyConfig instance = new KittyConfig();

	/** Which tiers pop the item up in your face like a totem. */
	public enum Popup { OFF, RNGESUS, CRAZY_RARE_AND_UP }

	// Drop animations
	public boolean dropAnimations = true;
	public DropTier minimumTier = DropTier.RARE;
	public boolean sounds = true;
	public Popup itemPopup = Popup.RNGESUS;
	public boolean showOdds = true;
	public boolean showPrice = true;
	/** Rare Crop chances are multiplied by this before tiering, since crops break far faster than mobs die. */
	public int cropMultiplier = 100;

	// Dungeon chests
	public boolean caseOpening = true;
	public boolean hideChestRewards = true;
	public float spinSeconds = 5.5F;

	// Other
	public boolean infoHud = true;
	public boolean logDrops = true;

	public static KittyConfig get() {
		return instance;
	}

	public static void load() {
		if (!Files.exists(FILE)) {
			save();
			return;
		}
		try (Reader reader = Files.newBufferedReader(FILE)) {
			KittyConfig loaded = GSON.fromJson(reader, KittyConfig.class);
			if (loaded != null) {
				instance = loaded;
			}
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Couldn't read {}, using defaults", FILE, e);
		}
		// Fields missing from an older file come back null
		if (instance.minimumTier == null) {
			instance.minimumTier = DropTier.RARE;
		}
		if (instance.itemPopup == null) {
			instance.itemPopup = Popup.RNGESUS;
		}
	}

	public static void save() {
		try (Writer writer = Files.newBufferedWriter(FILE)) {
			GSON.toJson(instance, writer);
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Couldn't save {}", FILE, e);
		}
	}

	public boolean shouldPopup(DropTier tier) {
		return switch (itemPopup) {
			case OFF -> false;
			case RNGESUS -> tier == DropTier.RNGESUS;
			case CRAZY_RARE_AND_UP -> tier.ordinal() >= DropTier.CRAZY_RARE.ordinal();
		};
	}
}
