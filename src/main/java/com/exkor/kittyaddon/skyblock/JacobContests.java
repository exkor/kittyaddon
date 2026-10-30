package com.exkor.kittyaddon.skyblock;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.exkor.kittyaddon.KittyAddon;
import com.exkor.kittyaddon.config.KittyConfig;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/**
 * Jacob's farming contests: the upcoming schedule and average medal brackets per crop from EliteBot
 * (api.elitebot.dev, refreshed hourly), and the live contest from the sidebar ("Jacob's Contest", "○ Wheat 18m30s",
 * "Collected 12,345"). Warns a minute before a contest that includes the crop you're farming.
 */
public final class JacobContests {
	private static final String SCHEDULE_URL = "https://api.elitebot.dev/contests/at/now";
	private static final String MEDALS_URL = "https://api.elitebot.dev/graph/medals/now";
	private static final long CONTEST_MS = 20 * 60_000;
	private static final long REFRESH_MS = 60 * 60_000;
	private static final long RETRY_MS = 5 * 60_000;
	private static final Pattern SIDEBAR_CROP = Pattern.compile("^(?:○|☘|\\S)?\\s*(.+?) (\\d+m)?(\\d+s)?$");
	private static final Pattern COLLECTED = Pattern.compile("(?:Collected|with) ([\\d,]+)");

	public enum Medal {
		BRONZE(0xC8763A), SILVER(0xD0D0D8), GOLD(0xFFC233), PLATINUM(0x5AE0D0), DIAMOND(0x6AD8FF);

		public final int color;

		Medal(int color) {
			this.color = color;
		}
	}

	/** Start time (epoch ms) to the contest's three crops. */
	private static volatile TreeMap<Long, List<Garden.Crop>> schedule = new TreeMap<>();
	private static volatile Map<Garden.Crop, Map<Medal, Long>> brackets = Map.of();
	private static long nextFetch;
	private static boolean fetching;
	private static long alertedFor;

	// Live contest from the sidebar
	private static Garden.Crop activeCrop;
	private static String timeLeft;
	private static long collected = -1;

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

	private JacobContests() {
	}

	/** Called a few times a second. */
	public static void update() {
		if (!KittyConfig.get().contestTracker || !SkyBlockState.isOnSkyBlock()) {
			activeCrop = null;
			return;
		}
		fetchIfStale();
		readSidebar();
		checkAlert();
	}

	private static void readSidebar() {
		activeCrop = null;
		timeLeft = null;
		collected = -1;
		List<String> lines = SkyBlockState.getSidebar();
		int header = lines.indexOf("Jacob's Contest");
		if (header < 0 || header + 1 >= lines.size()) {
			return;
		}
		Matcher crop = SIDEBAR_CROP.matcher(lines.get(header + 1));
		if (crop.matches()) {
			activeCrop = Garden.Crop.byName(crop.group(1));
			timeLeft = (crop.group(2) != null ? crop.group(2) : "") + (crop.group(3) != null ? crop.group(3) : "");
		}
		for (int i = header + 2; i < Math.min(lines.size(), header + 5); i++) {
			Matcher m = COLLECTED.matcher(lines.get(i));
			if (m.find()) {
				collected = Long.parseLong(m.group(1).replace(",", ""));
				break;
			}
		}
	}

	private static void checkAlert() {
		KittyConfig config = KittyConfig.get();
		Map.Entry<Long, List<Garden.Crop>> next = next();
		Garden.Crop farming = FarmingTracker.crop();
		if (!config.contestAlert || next == null || farming == null || !next.getValue().contains(farming)) {
			return;
		}
		long until = next.getKey() - System.currentTimeMillis();
		if (until > 0 && until <= 60_000 && alertedFor != next.getKey()) {
			alertedFor = next.getKey();
			Minecraft client = Minecraft.getInstance();
			client.gui.hud.setTimes(5, 50, 10);
			client.gui.hud.setTitle(Component.literal("JACOB'S CONTEST").withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD));
			client.gui.hud.setSubtitle(Component.literal(farming.label + " starts in 1 minute").withStyle(ChatFormatting.GRAY));
			if (config.sounds) {
				client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BELL.value(), 1.2F, 0.8F));
			}
		}
	}

	/** The contest running now (started under 20 minutes ago) or the next one, or {@code null}. */
	public static Map.Entry<Long, List<Garden.Crop>> current() {
		Map.Entry<Long, List<Garden.Crop>> entry = schedule.floorEntry(System.currentTimeMillis());
		return entry != null && System.currentTimeMillis() - entry.getKey() < CONTEST_MS ? entry : null;
	}

	public static Map.Entry<Long, List<Garden.Crop>> next() {
		return schedule.higherEntry(System.currentTimeMillis());
	}

	/** The crop of the contest you're in, from the sidebar, or {@code null}. */
	public static Garden.Crop activeCrop() {
		return activeCrop;
	}

	public static String timeLeft() {
		return timeLeft;
	}

	/** Your collected count in the running contest, or -1. */
	public static long collected() {
		return collected;
	}

	/** Average bracket thresholds for a crop, or an empty map before they load. */
	public static Map<Medal, Long> brackets(Garden.Crop crop) {
		return brackets.getOrDefault(crop, Map.of());
	}

	private static synchronized void fetchIfStale() {
		if (fetching || System.currentTimeMillis() < nextFetch) {
			return;
		}
		fetching = true;
		get(SCHEDULE_URL).thenAcceptBoth(get(MEDALS_URL), (scheduleBody, medalsBody) -> {
			boolean ok = parseSchedule(scheduleBody) & parseMedals(medalsBody);
			synchronized (JacobContests.class) {
				nextFetch = System.currentTimeMillis() + (ok ? REFRESH_MS : RETRY_MS);
				fetching = false;
			}
		});
	}

	private static java.util.concurrent.CompletableFuture<String> get(String url) {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
				.header("User-Agent", "KittyAddon").build();
		return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString())
				.thenApply(response -> response.statusCode() == 200 ? response.body() : null)
				.exceptionally(error -> {
					KittyAddon.LOGGER.warn("Contest fetch from {} failed: {}", url, error.toString());
					return null;
				});
	}

	private static boolean parseSchedule(String body) {
		if (body == null) {
			return false;
		}
		try {
			JsonObject contests = JsonParser.parseString(body).getAsJsonObject().getAsJsonObject("contests");
			TreeMap<Long, List<Garden.Crop>> parsed = new TreeMap<>();
			for (Map.Entry<String, JsonElement> entry : contests.entrySet()) {
				List<Garden.Crop> crops = new ArrayList<>();
				entry.getValue().getAsJsonArray().forEach(crop -> {
					Garden.Crop c = Garden.Crop.byName(crop.getAsString());
					if (c != null) {
						crops.add(c);
					}
				});
				parsed.put(Long.parseLong(entry.getKey()) * 1000, crops);
			}
			schedule = parsed;
			KittyAddon.LOGGER.info("Loaded {} upcoming Jacob's contests", parsed.size());
			return !parsed.isEmpty();
		} catch (Exception e) {
			KittyAddon.LOGGER.warn("Couldn't parse the contest schedule", e);
			return false;
		}
	}

	private static boolean parseMedals(String body) {
		if (body == null) {
			return false;
		}
		try {
			JsonObject json = JsonParser.parseString(body).getAsJsonObject().getAsJsonObject("brackets");
			Map<Garden.Crop, Map<Medal, Long>> parsed = new EnumMap<>(Garden.Crop.class);
			for (Garden.Crop crop : Garden.Crop.values()) {
				JsonObject medals = json.getAsJsonObject(crop.elite);
				if (medals == null) {
					continue;
				}
				Map<Medal, Long> thresholds = new EnumMap<>(Medal.class);
				for (Medal medal : Medal.values()) {
					JsonElement value = medals.get(medal.name().toLowerCase(java.util.Locale.ROOT));
					if (value != null) {
						thresholds.put(medal, value.getAsLong());
					}
				}
				parsed.put(crop, thresholds);
			}
			brackets = parsed;
			return true;
		} catch (Exception e) {
			KittyAddon.LOGGER.warn("Couldn't parse contest brackets", e);
			return false;
		}
	}
}
