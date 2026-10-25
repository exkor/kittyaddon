package com.exkor.kittyaddon.skyblock;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.exkor.kittyaddon.KittyAddon;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Util;

/**
 * Counts attempts since your last drop of each item and compares them with its odds: slayer bosses killed for
 * slayer drops, crops broken for Rare Crops, Kuudra runs for Kuudra loot, and runs per floor for dungeon loot
 * (dungeon chests have no fixed odds, so those only show the count). Saved to config/kittyaddon/tracker.json.
 */
public final class OverdueTracker {
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("kittyaddon").resolve("tracker.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Pattern SLAYER_COMPLETE = Pattern.compile("^SLAYER QUEST COMPLETE!$");
	/** End of a dungeon run: " ☠ Defeated Necron in 03m 12s". */
	private static final Pattern DUNGEON_DEFEATED = Pattern.compile("^. Defeated \\w+.*");
	private static final Pattern KUUDRA_DOWN = Pattern.compile("^KUUDRA DOWN!$");
	private static final Set<String> CROP_BLOCKS = Set.of("wheat", "carrots", "potatoes", "nether_wart", "cocoa",
			"sugar_cane", "cactus", "pumpkin", "melon", "red_mushroom", "brown_mushroom", "sunflower", "rose_bush",
			"wild_rose", "moonflower");
	private static final long SAVE_EVERY_MS = 30_000;
	/**
	 * Only slayer drops rarer than this are tracked. Guaranteed and common drops (Revenant Flesh at 100%, Foul Flesh
	 * at 16%) don't get a RARE DROP message, so their count would never reset and they'd look endlessly overdue.
	 */
	private static final double MAX_SLAYER_CHANCE = 10;

	/** Item name to attempts since it last dropped. */
	private static Map<String, Integer> attempts = new HashMap<>();
	private static boolean dirty;
	private static long lastSaveMs;

	/** What you're currently doing, for the HUD. */
	public enum Activity { SLAYER, DUNGEON, KUUDRA, CROPS }

	/** @param expected attempts you'd need on average, or {@code null} when the odds aren't fixed */
	public record Row(String item, int attempts, Double expected) {
		public Double ratio() {
			return expected != null ? attempts / expected : null;
		}
	}

	private OverdueTracker() {
	}

	public static void register() {
		load();
		ClientPlayerBlockBreakEvents.AFTER.register((level, player, pos, state) -> {
			if (isInGarden() && CROP_BLOCKS.contains(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath())) {
				for (String crop : cropItems()) {
					increment(crop, 1);
				}
			}
		});
	}

	/** Called for every game chat line while on SkyBlock. */
	public static void onChat(String text) {
		if (SLAYER_COMPLETE.matcher(text).matches() && SkyBlockState.getSlayerQuest() != null) {
			String boss = SkyBlockState.getSlayerQuest();
			DropChances.all().forEach((name, info) -> {
				if (isTrackedSlayerDrop(info, boss, name)) {
					increment(name, 1);
				}
			});
		} else if (DUNGEON_DEFEATED.matcher(text).matches() && DungeonLoot.currentFloor() != null) {
			DungeonLoot.pool(DungeonLoot.currentFloor(), null).keySet().forEach(name -> increment(name, 1));
		} else if (KUUDRA_DOWN.matcher(text).matches() && KuudraLoot.currentTier() != null) {
			KuudraLoot.pool(KuudraLoot.currentTier(), null).keySet().forEach(name -> increment(name, 1));
		}
	}

	/** You got the item: its count starts over. */
	public static void onDrop(String item) {
		if (Minecraft.getInstance().hasSingleplayerServer()) {
			return;
		}
		String name = item.startsWith("Enchanted Book (") ? item.substring(16, item.length() - 1) : item;
		if (attempts.put(name, 0) != null) {
			dirty = true;
		}
	}

	/** Called every client tick: saves at most every 30 seconds. */
	public static void tick() {
		if (dirty && Util.getMillis() - lastSaveMs > SAVE_EVERY_MS) {
			save();
		}
	}

	public static Activity currentActivity() {
		if (SkyBlockState.getSlayerQuest() != null) {
			return Activity.SLAYER;
		} else if (DungeonLoot.currentFloor() != null) {
			return Activity.DUNGEON;
		} else if (KuudraLoot.currentTier() != null) {
			return Activity.KUUDRA;
		} else if (isInGarden()) {
			return Activity.CROPS;
		}
		return null;
	}

	/** Header for the HUD, e.g. "Voidgloom Seraph IV" or "Catacombs M7". */
	public static String activityName(Activity activity) {
		return switch (activity) {
			case SLAYER -> SkyBlockState.getSlayerQuest();
			case DUNGEON -> "Catacombs " + DungeonLoot.currentFloor();
			case KUUDRA -> LootSource.kuudra(KuudraLoot.currentTier()).title().replace(" CHEST", "");
			case CROPS -> "Rare Crops";
		};
	}

	/** The rarest drops for an activity with their counts, rarest first. */
	public static List<Row> rows(Activity activity, int limit) {
		List<Row> rows = new ArrayList<>();
		switch (activity) {
			case SLAYER -> {
				String boss = SkyBlockState.getSlayerQuest();
				DropChances.all().forEach((name, info) -> {
					if (isTrackedSlayerDrop(info, boss, name)) {
						rows.add(new Row(name, attempts.getOrDefault(name, 0), 100 / info.slayer().get(boss)));
					}
				});
			}
			case DUNGEON -> DungeonLoot.pool(DungeonLoot.currentFloor(), null)
					.forEach((name, meter) -> rows.add(new Row(name, attempts.getOrDefault(name, 0), null)));
			case KUUDRA -> KuudraLoot.pool(KuudraLoot.currentTier(), null)
					.forEach((name, chance) -> rows.add(new Row(name, attempts.getOrDefault(name, 0), 100 / chance)));
			case CROPS -> cropItems().forEach(name ->
					rows.add(new Row(name, attempts.getOrDefault(name, 0), 100 / DropChances.get(name).chance())));
		}
		Comparator<Row> rarest = activity == Activity.DUNGEON
				? Comparator.comparingLong((Row r) -> DungeonLoot.pool(DungeonLoot.currentFloor(), null).get(r.item())).reversed()
				: Comparator.comparingDouble((Row r) -> r.expected()).reversed();
		rows.sort(rarest);
		return rows.subList(0, Math.min(limit, rows.size()));
	}

	/** Every item with attempts counted, for /kittyaddon overdue: most overdue first. */
	public static List<Row> all() {
		List<Row> rows = new ArrayList<>();
		attempts.forEach((name, count) -> {
			if (count > 0) {
				rows.add(new Row(name, count, expectedAnywhere(name)));
			}
		});
		rows.sort(Comparator.comparingDouble((Row r) -> r.ratio() != null ? r.ratio() : -1).reversed()
				.thenComparing(Comparator.comparingInt(Row::attempts).reversed()));
		return rows;
	}

	/** Best known odds for an item outside any particular activity. */
	private static Double expectedAnywhere(String name) {
		DropChances.DropInfo info = DropChances.get(name);
		if (info == null) {
			return null;
		}
		if (!info.slayer().isEmpty()) {
			return 100 / info.slayer().values().stream().mapToDouble(Double::doubleValue).max().orElseThrow();
		}
		if (info.crop() && info.chance() != null) {
			return 100 / info.chance();
		}
		if (info.chest() != null) {
			return 100 / info.chest();
		}
		return null;
	}

	private static List<String> cropItems() {
		List<String> crops = new ArrayList<>();
		DropChances.all().forEach((name, info) -> {
			if (info.crop() && info.chance() != null) {
				crops.add(name);
			}
		});
		return crops;
	}

	private static boolean isTrackedSlayerDrop(DropChances.DropInfo info, String boss, String name) {
		Double chance = info.slayer().get(boss);
		return chance != null && chance < MAX_SLAYER_CHANCE && !isBookAlias(name);
	}

	/** Books exist as both "Smite VI" and "Enchanted Book (Smite VI)"; count them once. */
	private static boolean isBookAlias(String name) {
		return name.startsWith("Enchanted Book (");
	}

	private static boolean isInGarden() {
		String area = SkyBlockState.getArea();
		return SkyBlockState.isOnSkyBlock() && (area.contains("Garden") || area.contains("Plot"));
	}

	private static void increment(String name, int by) {
		attempts.merge(name, by, Integer::sum);
		dirty = true;
	}

	private static void load() {
		if (!Files.exists(FILE)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(FILE)) {
			Map<String, Integer> loaded = GSON.fromJson(reader, new TypeToken<Map<String, Integer>>() { }.getType());
			if (loaded != null) {
				attempts = new HashMap<>(loaded);
			}
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Couldn't read {}", FILE, e);
		}
	}

	private static void save() {
		lastSaveMs = Util.getMillis();
		dirty = false;
		try {
			Files.createDirectories(FILE.getParent());
			try (Writer writer = Files.newBufferedWriter(FILE)) {
				GSON.toJson(attempts, writer);
			}
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Couldn't save {}", FILE, e);
		}
	}
}
