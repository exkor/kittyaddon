package com.exkor.kittyaddon.skyblock;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.exkor.kittyaddon.KittyAddon;
import com.exkor.kittyaddon.animation.DropAnimations;
import com.exkor.kittyaddon.animation.DropTier;
import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.kitty.Kitty;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

/**
 * Trophy fish caught per tier, from "TROPHY FISH! You caught a Lavahorse DIAMOND!", with Hypixel's pity counts:
 * a Gold is guaranteed after 100 catches of a fish without one, a Diamond after 600. Gold and Diamond catches get
 * the drop animation. Saved to config/kittyaddon/trophy.json; fish and icons come from the NEU repo.
 */
public final class TrophyFish {
	private static final String RESOURCE = "/assets/kittyaddon/trophy_fish.json";
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("kittyaddon").resolve("trophy.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	/** The line starts with a private-use trophy icon, so find rather than match from the start. */
	private static final Pattern CAUGHT = Pattern.compile("TROPHY FISH! You caught (?:an? )?(.+?) (BRONZE|SILVER|GOLD|DIAMOND)!$");
	public static final List<String> TIERS = List.of("BRONZE", "SILVER", "GOLD", "DIAMOND");
	public static final int GOLD_PITY = 100;
	public static final int DIAMOND_PITY = 600;
	/** The two rarest fish: their Diamonds get the RNGesus animation. */
	private static final List<String> RAREST = List.of("Golden Fish", "Obfuscated-3");

	/** Tier name to item visuals. */
	private record Fish(String name, String id, Map<String, String[]> tiers) {
	}

	/** What's saved: catches per fish per tier, and catches since the last Gold / Diamond of each fish. */
	private static final class Data {
		Map<String, int[]> counts = new HashMap<>();
		Map<String, Integer> sinceGold = new HashMap<>();
		Map<String, Integer> sinceDiamond = new HashMap<>();
	}

	private static final Map<String, Fish> FISH = new LinkedHashMap<>();
	/** Chat name, simplified ("obfuscated1"), to the NEU name ("Obfuscated-1"). */
	private static final Map<String, String> BY_KEY = new HashMap<>();
	private static Data data = new Data();

	static {
		loadFish();
	}

	private TrophyFish() {
	}

	public static void register() {
		load();
	}

	/** Called for every game chat line while on SkyBlock. */
	public static void onChat(String text) {
		handle(text, false);
	}

	/** Runs a line through detection; simulated catches play the animation without being counted. */
	public static boolean handle(String text, boolean simulated) {
		Matcher m = CAUGHT.matcher(text);
		if (!m.find()) {
			return false;
		}
		String name = BY_KEY.get(key(m.group(1)));
		if (name == null) {
			KittyAddon.LOGGER.warn("Unknown trophy fish {}", m.group(1));
			return false;
		}
		String tier = m.group(2);
		// Pity counts before this catch, for the animation
		int sinceGold = data.sinceGold.getOrDefault(name, 0) + 1;
		int sinceDiamond = data.sinceDiamond.getOrDefault(name, 0) + 1;
		if (!simulated && !Minecraft.getInstance().hasSingleplayerServer()) {
			record(name, tier);
			Kitty.onTrophyFish(tier);
		}
		if (tier.equals("GOLD") || tier.equals("DIAMOND")) {
			alert(name, tier, tier.equals("GOLD") ? sinceGold : sinceDiamond);
		}
		return true;
	}

	private static void record(String name, String tier) {
		data.counts.computeIfAbsent(name, n -> new int[TIERS.size()])[TIERS.indexOf(tier)]++;
		data.sinceGold.merge(name, 1, Integer::sum);
		data.sinceDiamond.merge(name, 1, Integer::sum);
		if (tier.equals("GOLD")) {
			data.sinceGold.put(name, 0);
		} else if (tier.equals("DIAMOND")) {
			data.sinceDiamond.put(name, 0);
		}
		save();
	}

	private static void alert(String name, String tier, int catches) {
		if (!KittyConfig.get().trophyAlerts) {
			return;
		}
		boolean diamond = tier.equals("DIAMOND");
		DropTier animation = diamond ? RAREST.contains(name) ? DropTier.RNGESUS : DropTier.CRAZY_RARE : DropTier.VERY_RARE;
		int count = count(name, tier);
		String subtitle = String.format(Locale.ROOT, "%s · %,d catches since your last%s", ordinal(Math.max(count, 1)), catches,
				catches >= (diamond ? DIAMOND_PITY : GOLD_PITY) ? " (pity)" : "");
		DropAnimations.play(animation, tier + " TROPHY FISH!", icon(name, tier),
				(diamond ? "Diamond " : "Gold ") + name, diamond ? 0x55FFFF : 0xFFAA00, subtitle);
	}

	private static String ordinal(int n) {
		String suffix = n % 100 >= 11 && n % 100 <= 13 ? "th" : switch (n % 10) {
			case 1 -> "st";
			case 2 -> "nd";
			case 3 -> "rd";
			default -> "th";
		};
		return "Your " + n + suffix;
	}

	/** "Obfuscated 1", "Steaming-Hot Flounder" -> letters and digits only, lowercase. */
	private static String key(String name) {
		return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
	}

	public static List<String> names() {
		return List.copyOf(FISH.keySet());
	}

	public static int count(String fish, String tier) {
		int[] counts = data.counts.get(fish);
		return counts == null ? 0 : counts[TIERS.indexOf(tier)];
	}

	public static int sinceGold(String fish) {
		return data.sinceGold.getOrDefault(fish, 0);
	}

	public static int sinceDiamond(String fish) {
		return data.sinceDiamond.getOrDefault(fish, 0);
	}

	public static ItemStack icon(String fish, String tier) {
		String[] look = FISH.get(fish).tiers().get(tier);
		return look == null ? DropChances.createStack(null, null, null, null)
				: DropChances.createStack(look[0], look[1], look[2], null);
	}

	private static void loadFish() {
		try (InputStream in = TrophyFish.class.getResourceAsStream(RESOURCE)) {
			if (in == null) {
				KittyAddon.LOGGER.warn("Missing {}, trophy fish won't be tracked", RESOURCE);
				return;
			}
			JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			json.entrySet().forEach(entry -> {
				JsonObject fish = entry.getValue().getAsJsonObject();
				Map<String, String[]> tiers = new HashMap<>();
				fish.getAsJsonObject("tiers").entrySet().forEach(t -> {
					JsonObject look = t.getValue().getAsJsonObject();
					tiers.put(t.getKey(), new String[] {
							look.get("item").getAsString(),
							look.has("model") ? look.get("model").getAsString() : null,
							look.has("texture") ? look.get("texture").getAsString() : null});
				});
				FISH.put(entry.getKey(), new Fish(entry.getKey(), fish.get("id").getAsString(), tiers));
				BY_KEY.put(key(entry.getKey()), entry.getKey());
			});
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Failed to load {}", RESOURCE, e);
		}
	}

	private static void load() {
		if (!Files.exists(FILE)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(FILE)) {
			Data loaded = GSON.fromJson(reader, Data.class);
			if (loaded != null) {
				data = loaded;
			}
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Couldn't read {}", FILE, e);
		}
		if (data.counts == null) {
			data.counts = new HashMap<>();
		}
		if (data.sinceGold == null) {
			data.sinceGold = new HashMap<>();
		}
		if (data.sinceDiamond == null) {
			data.sinceDiamond = new HashMap<>();
		}
	}

	private static void save() {
		try {
			Files.createDirectories(FILE.getParent());
			try (Writer writer = Files.newBufferedWriter(FILE)) {
				GSON.toJson(data, writer);
			}
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Couldn't save {}", FILE, e);
		}
	}
}
