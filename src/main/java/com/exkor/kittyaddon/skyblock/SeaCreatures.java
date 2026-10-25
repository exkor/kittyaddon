package com.exkor.kittyaddon.skyblock;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import com.exkor.kittyaddon.KittyAddon;
import com.exkor.kittyaddon.animation.DropAnimations;
import com.exkor.kittyaddon.animation.DropTier;
import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.kitty.Kitty;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;

/**
 * Sea creature catches, from the message Hypixel sends when you hook one ("You have angered a legendary
 * creature... Lord Jawbus has arrived."). Rare ones (Lord Jawbus, Thunder, Water Hydra, ...) get the drop
 * animation with their head as the icon and how many catches it took. Catch messages, rarities and drop
 * tables come from SkyHanni's and NEU's repos via {@code scripts/gen_drop_chances.py}.
 */
public final class SeaCreatures {
	private static final String RESOURCE = "/assets/kittyaddon/sea_creatures.json";
	private static final Pattern DOUBLE_HOOK = Pattern.compile("^It's a Double Hook!(?: Woot woot!)?$");
	/** A double hook message comes right before the catch it doubles. */
	private static final long DOUBLE_HOOK_MS = 2_000;
	/** You count as fishing for this long after a catch, for the overdue HUD. */
	private static final long FISHING_MS = 3 * 60_000;
	private static final List<String> RARITIES = List.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC");

	/**
	 * @param category where it's fished, e.g. "LAVA_CRIMSON_ISLE" or "WATER"; rare creatures are counted against
	 *                 catches in the same category
	 * @param drops    rare drops (under 10%) with their chance per kill
	 */
	public record Creature(String name, String message, String rarity, boolean rare, String category,
			String item, String model, String texture, Map<String, Double> drops) {
		public ItemStack icon() {
			return DropChances.createStack(item, model, texture, null);
		}

		public int rarityIndex() {
			return RARITIES.indexOf(rarity);
		}

		/** Hypixel's rarity color. */
		public int color() {
			return switch (rarity) {
				case "UNCOMMON" -> 0x55FF55;
				case "RARE" -> 0x5555FF;
				case "EPIC" -> 0xAA00AA;
				case "LEGENDARY" -> 0xFFAA00;
				case "MYTHIC" -> 0xFF55FF;
				default -> 0xFFFFFF;
			};
		}
	}

	private static final Map<String, Creature> BY_NAME = new LinkedHashMap<>();
	private static final Map<String, Creature> BY_MESSAGE = new LinkedHashMap<>();
	private static long doubleHookMs;
	private static long lastCatchMs;
	private static String lastCategory;

	static {
		load();
	}

	private SeaCreatures() {
	}

	/** Called for every game chat line while on SkyBlock (cleaned of formatting). */
	public static void onChat(String text) {
		if (DOUBLE_HOOK.matcher(text).matches()) {
			doubleHookMs = Util.getMillis();
			return;
		}
		Creature creature = BY_MESSAGE.get(text);
		if (creature == null) {
			return;
		}
		boolean doubleHook = Util.getMillis() - doubleHookMs < DOUBLE_HOOK_MS;
		doubleHookMs = 0;
		caught(creature, doubleHook ? 2 : 1);
	}

	private static void caught(Creature creature, int count) {
		lastCatchMs = Util.getMillis();
		lastCategory = creature.category();
		Integer streak = OverdueTracker.onCatch(creature, count);
		Kitty.onCatch(creature.rare());
		KittyAddon.LOGGER.info("Caught {}x {} ({} catches since the last one)", count, creature.name(), streak);
		if (creature.rare() && KittyConfig.get().seaCreatureAlerts) {
			alert(creature, count, streak);
		}
	}

	private static void alert(Creature creature, int count, Integer streak) {
		KittyConfig config = KittyConfig.get();
		if (config.mythicOnly && !creature.rarity().equals("MYTHIC")) {
			return;
		}
		DropTier tier = switch (creature.rarity()) {
			case "MYTHIC" -> DropTier.RNGESUS;
			case "LEGENDARY" -> DropTier.CRAZY_RARE;
			default -> DropTier.VERY_RARE;
		};
		String title = (count > 1 ? "DOUBLE " : "") + creature.rarity() + " SEA CREATURE!";
		String subtitle = streak == null ? "First one tracked"
				: streak == 1 ? "Back to back!"
				: String.format(Locale.ROOT, "%,d catches since your last", streak);
		DropAnimations.play(tier, title, creature.icon(), creature.name(), creature.color(), subtitle);
	}

	/** Runs a fake catch (for /kittyaddon testcatch), alert included. */
	public static boolean simulate(String name, boolean doubleHook) {
		Creature creature = BY_NAME.get(name);
		if (creature == null) {
			return false;
		}
		Integer streak = OverdueTracker.sinceLast(creature.name());
		alert(creature, doubleHook ? 2 : 1, streak);
		return true;
	}

	/** Whether you've caught something recently. */
	public static boolean isFishing() {
		return lastCategory != null && Util.getMillis() - lastCatchMs < FISHING_MS;
	}

	/** Where you're fishing, from your last catch, or {@code null}. */
	public static String lastCategory() {
		return lastCategory;
	}

	public static Creature get(String name) {
		return BY_NAME.get(name);
	}

	public static Map<String, Creature> all() {
		return BY_NAME;
	}

	/** Best chance (percent) for the item from any sea creature, or {@code null}. */
	public static Double bestDropChance(String item) {
		return BY_NAME.values().stream()
				.map(c -> c.drops().get(item))
				.filter(chance -> chance != null)
				.max(Double::compare)
				.orElse(null);
	}

	private static void load() {
		try (InputStream in = SeaCreatures.class.getResourceAsStream(RESOURCE)) {
			if (in == null) {
				KittyAddon.LOGGER.warn("Missing {}, sea creatures won't be detected", RESOURCE);
				return;
			}
			JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			json.entrySet().forEach(entry -> {
				JsonObject c = entry.getValue().getAsJsonObject();
				Map<String, Double> drops = new LinkedHashMap<>();
				if (c.has("drops")) {
					c.getAsJsonObject("drops").entrySet().forEach(d -> drops.put(d.getKey(), d.getValue().getAsDouble()));
				}
				Creature creature = new Creature(entry.getKey(), c.get("message").getAsString(), c.get("rarity").getAsString(),
						c.get("rare").getAsBoolean(), c.get("category").getAsString(),
						c.has("item") ? c.get("item").getAsString() : null,
						c.has("model") ? c.get("model").getAsString() : null,
						c.has("texture") ? c.get("texture").getAsString() : null,
						Collections.unmodifiableMap(drops));
				BY_NAME.put(creature.name(), creature);
				BY_MESSAGE.put(creature.message(), creature);
			});
			KittyAddon.LOGGER.info("Loaded {} sea creatures", BY_NAME.size());
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Failed to load {}", RESOURCE, e);
		}
	}
}
