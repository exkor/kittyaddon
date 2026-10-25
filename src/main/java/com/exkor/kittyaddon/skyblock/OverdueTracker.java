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
 * (dungeon chests have no fixed odds, so those only show the count), and sea creatures caught for their drops.
 * Rare sea creatures themselves count catches since your last one. Saved to config/kittyaddon/tracker.json.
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

	/** Keys for sea creature counts: catches since your last one, and how many you've caught in total. */
	private static final String SINCE = "since:";
	private static final String CAUGHT = "caught:";

	/** Item name to attempts since it last dropped (plus the sea creature counts above). */
	private static Map<String, Integer> attempts = new HashMap<>();
	private static boolean dirty;
	private static long lastSaveMs;

	/** What you're currently doing, for the HUD. */
	public enum Activity { SLAYER, DUNGEON, KUUDRA, CROPS, FISHING }

	/**
	 * @param expected attempts you'd need on average, or {@code null} when the odds aren't fixed
	 * @param unit     what's counted when there are no odds ("runs", "catches")
	 */
	public record Row(String item, int attempts, Double expected, String unit) {
		public Row(String item, int attempts, Double expected) {
			this(item, attempts, expected, "runs");
		}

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

	/**
	 * A sea creature was caught ({@code count} is 2 on a double hook): its drops get an attempt, other rare creatures
	 * fished in the same place get a catch, and its own count starts over.
	 * @return catches it took since the last one if it's a rare creature (null if none were counted yet)
	 */
	public static Integer onCatch(SeaCreatures.Creature creature, int count) {
		if (Minecraft.getInstance().hasSingleplayerServer()) {
			return sinceLast(creature.name());
		}
		increment(CAUGHT + creature.name(), count);
		creature.drops().keySet().forEach(drop -> increment(drop, count));
		Integer streak = null;
		for (SeaCreatures.Creature rare : SeaCreatures.all().values()) {
			if (!rare.rare() || !rare.category().equals(creature.category())) {
				continue;
			}
			if (rare == creature) {
				// The catch that got it counts toward it, and on a double hook the second one starts the new count
				Integer before = attempts.put(SINCE + rare.name(), count - 1);
				streak = before != null ? before + 1 : null;
			} else {
				increment(SINCE + rare.name(), count);
			}
		}
		dirty = true;
		return streak;
	}

	/** Catches since your last of this sea creature, or {@code null} if none were counted. */
	public static Integer sinceLast(String creature) {
		return attempts.get(SINCE + creature);
	}

	/** How many of this sea creature you've caught. */
	public static int caught(String creature) {
		return attempts.getOrDefault(CAUGHT + creature, 0);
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
		} else if (SeaCreatures.isFishing()) {
			return Activity.FISHING;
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
			case FISHING -> "Fishing";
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
			case FISHING -> {
				return fishingRows(limit);
			}
		}
		Comparator<Row> rarest = activity == Activity.DUNGEON
				? Comparator.comparingLong((Row r) -> DungeonLoot.pool(DungeonLoot.currentFloor(), null).get(r.item())).reversed()
				: Comparator.comparingDouble((Row r) -> r.expected()).reversed();
		rows.sort(rarest);
		return rows.subList(0, Math.min(limit, rows.size()));
	}

	/**
	 * Rare sea creatures fished where you last caught something (rarest first, with catches since your last),
	 * then their drops rarest first.
	 */
	private static List<Row> fishingRows(int limit) {
		List<SeaCreatures.Creature> rare = SeaCreatures.all().values().stream()
				.filter(c -> c.rare() && c.category().equals(SeaCreatures.lastCategory()))
				.sorted(Comparator.comparingInt(SeaCreatures.Creature::rarityIndex).reversed())
				.toList();
		List<Row> rows = new ArrayList<>();
		rare.forEach(c -> rows.add(new Row(c.name(), attempts.getOrDefault(SINCE + c.name(), 0), null, "catches")));
		Map<String, Double> drops = new HashMap<>();
		rare.forEach(c -> c.drops().forEach((drop, chance) -> drops.merge(drop, chance, Math::max)));
		drops.entrySet().stream()
				.sorted(Map.Entry.comparingByValue())
				.forEach(e -> rows.add(new Row(e.getKey(), attempts.getOrDefault(e.getKey(), 0), 100 / e.getValue())));
		return rows.subList(0, Math.min(limit, rows.size()));
	}

	/** Every item with attempts counted, for /kittyaddon overdue: most overdue first. */
	public static List<Row> all() {
		List<Row> rows = new ArrayList<>();
		attempts.forEach((name, count) -> {
			if (count <= 0 || name.startsWith(CAUGHT)) {
				return;
			}
			if (name.startsWith(SINCE)) {
				rows.add(new Row(name.substring(SINCE.length()), count, null, "catches"));
			} else {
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
		Double sea = SeaCreatures.bestDropChance(name);
		return sea != null ? 100 / sea : null;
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
