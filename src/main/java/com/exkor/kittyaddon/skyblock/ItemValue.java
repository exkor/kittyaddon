package com.exkor.kittyaddon.skyblock;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.exkor.kittyaddon.KittyAddon;
import com.google.gson.JsonParser;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * What chest loot is worth, from live prices: item stacks (by their SkyBlock id) and lines of item names (the
 * Croesus chest lore), plus the cost lines under them (coins, Dungeon Chest Keys and Kuudra keys).
 * Display names map to ids through {@code item_ids.json}, generated from the NEU repo.
 */
public final class ItemValue {
	private static final String RESOURCE = "/assets/kittyaddon/item_ids.json";
	private static final Map<String, String> IDS = load();
	/** "Wither Essence x20", shown as its own item in chests. */
	private static final Pattern ESSENCE = Pattern.compile("^(\\w+) Essence x([\\d,]+)$");
	/** "Kraken Shard x1", "Enchanted Ice x64". */
	private static final Pattern COUNT = Pattern.compile("^(.+?) x([\\d,]+)$");
	private static final Pattern BOOK = Pattern.compile("^Enchanted Book \\((.+)\\)$");
	private static final Pattern COINS = Pattern.compile("^([\\d,]+) Coins$");

	/**
	 * Kuudra keys can't be traded, so they cost what the Emissary charges: coins, Enchanted Red Sand or Mycelium
	 * (whichever is cheaper) and 2 Corrupted Nether Stars. Name to {coins, sand}.
	 */
	private static final Map<String, long[]> KUUDRA_KEYS = Map.of(
			"Kuudra Key", new long[] {200_000, 2},
			"Hot Kuudra Key", new long[] {400_000, 6},
			"Burning Kuudra Key", new long[] {750_000, 20},
			"Fiery Kuudra Key", new long[] {1_500_000, 60},
			"Infernal Kuudra Key", new long[] {3_000_000, 120});

	private ItemValue() {
	}

	/** SkyBlock id for an item's display name, or {@code null}. */
	public static String idOf(String name) {
		return IDS.get(name);
	}

	/** Worth of a chest slot in coins, or {@code null} if it isn't a priced SkyBlock item (or isn't an item). */
	public static Double ofStack(ItemStack stack) {
		String name = SkyBlockState.clean(stack.getHoverName().getString());
		Double essence = essence(name);
		if (essence != null) {
			return essence;
		}
		String id = id(stack);
		if (id == null) {
			return ofName(name);
		}
		Double price = Prices.get(id);
		return price != null ? price * stack.getCount() : null;
	}

	/** The stack's SkyBlock id ("NECRON_HANDLE"), with books as "ULTIMATE_WISDOM;1"; {@code null} for menu items. */
	public static String id(ItemStack stack) {
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		if (data == null) {
			return null;
		}
		CompoundTag tag = data.copyTag();
		String id = tag.getStringOr("id", "");
		if (id.isEmpty()) {
			return null;
		}
		if (id.equals("ENCHANTED_BOOK")) {
			CompoundTag enchants = tag.getCompound("enchantments").orElse(null);
			if (enchants != null && enchants.keySet().size() == 1) {
				String enchant = enchants.keySet().iterator().next();
				return enchant.toUpperCase(Locale.ROOT) + ";" + enchants.getIntOr(enchant, 1);
			}
		}
		return id;
	}

	/** Worth of an item named in a lore line, e.g. "Necron's Handle", "Wither Essence x20", "Enchanted Book (Bank I)". */
	public static Double ofName(String line) {
		Double essence = essence(line);
		if (essence != null) {
			return essence;
		}
		String name = line;
		int count = 1;
		Matcher counted = COUNT.matcher(line);
		if (counted.matches() && IDS.containsKey(counted.group(1))) {
			name = counted.group(1);
			count = parseInt(counted.group(2));
		}
		Matcher book = BOOK.matcher(name);
		String id = IDS.get(name);
		if (id == null && book.matches()) {
			id = IDS.get(book.group(1));
		}
		Double price = Prices.get(id);
		return price != null ? price * count : null;
	}

	/** Whether a lore line names something we know, priced or not (to tell loot apart from description text). */
	public static boolean isItem(String line) {
		Matcher counted = COUNT.matcher(line);
		Matcher book = BOOK.matcher(line);
		return IDS.containsKey(line) || ESSENCE.matcher(line).matches()
				|| counted.matches() && IDS.containsKey(counted.group(1)) || book.matches() && IDS.containsKey(book.group(1));
	}

	private static Double essence(String name) {
		Matcher essence = ESSENCE.matcher(name);
		if (!essence.matches()) {
			return null;
		}
		Double price = Prices.get("ESSENCE_" + essence.group(1).toUpperCase(Locale.ROOT));
		return price != null ? price * parseInt(essence.group(2)) : null;
	}

	/**
	 * What one line under a chest's "Cost" costs: "5,000,000 Coins", "FREE", "Dungeon Chest Key" or a Kuudra key.
	 * {@code null} if the line isn't a cost, NaN if it is but has no price yet.
	 */
	public static Double cost(String line) {
		Matcher coins = COINS.matcher(line);
		if (coins.matches()) {
			return (double) Long.parseLong(coins.group(1).replace(",", ""));
		}
		if (line.equals("FREE")) {
			return 0.0;
		}
		if (line.equals("Dungeon Chest Key")) {
			Double price = Prices.get("DUNGEON_CHEST_KEY");
			return price != null ? price : Double.NaN;
		}
		long[] key = KUUDRA_KEYS.get(line);
		if (key != null) {
			Double redSand = Prices.get("ENCHANTED_RED_SAND");
			Double mycelium = Prices.get("ENCHANTED_MYCELIUM");
			Double star = Prices.get("CORRUPTED_NETHER_STAR");
			if (redSand == null && mycelium == null || star == null) {
				return (double) key[0];
			}
			double sand = Math.min(redSand != null ? redSand : Double.MAX_VALUE, mycelium != null ? mycelium : Double.MAX_VALUE);
			return key[0] + key[1] * sand + 2 * star;
		}
		return null;
	}

	private static int parseInt(String number) {
		return Integer.parseInt(number.replace(",", ""));
	}

	private static Map<String, String> load() {
		Map<String, String> ids = new HashMap<>();
		try (InputStream in = ItemValue.class.getResourceAsStream(RESOURCE)) {
			if (in == null) {
				KittyAddon.LOGGER.warn("Missing {}, chest values only use item ids", RESOURCE);
				return ids;
			}
			JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().entrySet()
					.forEach(entry -> ids.put(entry.getKey(), entry.getValue().getAsString()));
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Failed to load {}", RESOURCE, e);
		}
		return ids;
	}
}
