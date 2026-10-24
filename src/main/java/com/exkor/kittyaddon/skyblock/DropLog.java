package com.exkor.kittyaddon.skyblock;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.exkor.kittyaddon.KittyAddon;
import com.exkor.kittyaddon.animation.DropTier;
import com.exkor.kittyaddon.config.KittyConfig;
import com.google.gson.Gson;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

/** History of rare drops, one JSON object per line in config/kittyaddon/drops.jsonl. */
public final class DropLog {
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("kittyaddon").resolve("drops.jsonl");
	private static final Gson GSON = new Gson();

	/**
	 * @param source "drop", "crop", "pet" or "chest"
	 * @param chance drop chance in percent, or {@code null}
	 * @param meter  RNG meter score for chest loot, or {@code null}
	 * @param price  coins at the time of the drop, or {@code null} if prices hadn't loaded
	 */
	public record Entry(String time, String item, DropTier tier, String source, Double chance, Long meter, Double price) {
	}

	private DropLog() {
	}

	public static void record(String item, DropTier tier, String source, Double chance, Long meter, String priceId) {
		// Singleplayer drops are tests (renamed chests etc.), not real loot
		if (!KittyConfig.get().logDrops || Minecraft.getInstance().hasSingleplayerServer()) {
			return;
		}
		Entry entry = new Entry(Instant.now().toString(), item, tier, source, chance, meter, Prices.get(priceId));
		try {
			Files.createDirectories(FILE.getParent());
			try (BufferedWriter writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8,
					StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
				writer.write(GSON.toJson(entry));
				writer.newLine();
			}
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Couldn't write to {}", FILE, e);
		}
	}

	/** All logged drops, oldest first. */
	public static List<Entry> read() {
		List<Entry> entries = new ArrayList<>();
		if (!Files.exists(FILE)) {
			return entries;
		}
		try {
			for (String line : Files.readAllLines(FILE, StandardCharsets.UTF_8)) {
				if (!line.isBlank()) {
					try {
						entries.add(GSON.fromJson(line, Entry.class));
					} catch (Exception e) {
						KittyAddon.LOGGER.warn("Skipping bad drop log line: {}", line);
					}
				}
			}
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Couldn't read {}", FILE, e);
		}
		return entries;
	}
}
