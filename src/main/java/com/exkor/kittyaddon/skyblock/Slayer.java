package com.exkor.kittyaddon.skyblock;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.exkor.kittyaddon.KittyAddon;
import com.exkor.kittyaddon.animation.CaseOpening;
import com.exkor.kittyaddon.animation.DropAnimations;
import com.exkor.kittyaddon.animation.DropTier;
import com.exkor.kittyaddon.config.KittyConfig;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * Slayer quest state from the sidebar ("Slay the boss!" / "Boss slain!") for boss spawn and kill alerts with a kill
 * timer, and the slayer RNG meter: the selected drop (from chat or the RNG Meter menu) and stored XP (from the boss
 * summary in chat). Saved to config/kittyaddon/slayer.json.
 */
public final class Slayer {
	public static final List<String> TYPES = List.of("Revenant Horror", "Tarantula Broodfather", "Sven Packmaster",
			"Voidgloom Seraph", "Inferno Demonlord", "Riftstalker Bloodfiend");
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("kittyaddon").resolve("slayer.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	/** "   RNG Meter - 728,269 Stored XP" in the boss summary. */
	private static final Pattern STORED_XP = Pattern.compile("^RNG Meter - ([\\d,]+) Stored XP$");
	/** "You set your Revenant Horror RNG Meter to drop Warden Heart!" */
	private static final Pattern SET_DROP = Pattern.compile("^You set your (.+) RNG Meter to drop (.+)!$");
	private static final Pattern RNG_MENU = Pattern.compile("^(.+) RNG Meter$");
	/**
	 * The meter paying out: "RNG METER! Reselected the Warden Heart for Revenant Horror! CLICK HERE to select a new
	 * drop!" (same shape as the confirmed dungeon message, with the slayer's name).
	 */
	private static final Pattern PAYOUT = Pattern.compile("^RNG METER! Reselected the (.+) for (.+?)! CLICK HERE.*");
	/** How long after a payout a drop message for the same item is treated as part of it. */
	private static final long PAYOUT_MS = 10_000;
	private static final int MAX_HISTORY = 100;

	public enum State { NONE, GRINDING, BOSS, SLAIN }

	/** Saved per slayer type. */
	public static final class Meter {
		public String item;
		public long stored = -1;
		/** Meter XP gained by the last boss, measured from consecutive summaries. */
		public long lastGain;
	}

	private static final class Data {
		Map<String, Meter> meters = new HashMap<>();
		/** Fastest kill per boss tier ("Voidgloom Seraph IV") in ms. */
		Map<String, Long> bestKillMs = new HashMap<>();
		/** Recent kill times per boss tier in ms, oldest first. */
		Map<String, List<Long>> killHistory = new HashMap<>();
	}

	private static Data data = new Data();
	private static State state = State.NONE;
	private static String quest;
	/** Last quest seen, so the summary after it ends still knows the slayer. */
	private static String lastQuest;
	private static long bossSpawnMs;
	private static long lastKillMs = -1;
	private static String payoutItem;
	private static long payoutMs;

	private Slayer() {
	}

	public static void register() {
		load();
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			Matcher menu = RNG_MENU.matcher(SkyBlockState.clean(screen.getTitle().getString()));
			if (screen instanceof AbstractContainerScreen<?> && menu.matches() && TYPES.contains(menu.group(1))) {
				String type = menu.group(1);
				ScreenEvents.afterTick(screen).register(s -> readSelected(s, type));
			}
		});
	}

	/** Called after each sidebar update. */
	public static void update() {
		quest = SkyBlockState.getSlayerQuest();
		if (quest != null) {
			lastQuest = quest;
		}
		String status = SkyBlockState.getSlayerStatus();
		State next = quest == null ? State.NONE
				: "Slay the boss!".equals(status) ? State.BOSS
				: "Boss slain!".equals(status) ? State.SLAIN
				: State.GRINDING;
		if (next == State.BOSS && state != State.BOSS) {
			bossSpawnMs = Util.getMillis();
			alert(Component.literal("BOSS SPAWNED").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
					Component.literal(quest).withStyle(ChatFormatting.GRAY), true);
		} else if (state == State.BOSS && next != State.BOSS && lastQuest != null) {
			long time = Util.getMillis() - bossSpawnMs;
			lastKillMs = time;
			com.exkor.kittyaddon.features.slayer.SlayerProfit.onKill(lastQuest);
			List<Long> history = data.killHistory.computeIfAbsent(lastQuest, q -> new ArrayList<>());
			history.add(time);
			if (history.size() > MAX_HISTORY) {
				history.removeFirst();
			}
			Long best = data.bestKillMs.get(lastQuest);
			boolean record = best == null || time < best;
			if (record) {
				data.bestKillMs.put(lastQuest, time);
				save();
			}
			String subtitle = "in " + formatTime(time) + (record ? " (new best!)" : " (best " + formatTime(best) + ")");
			alert(Component.literal("BOSS SLAIN").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD),
					Component.literal(subtitle).withStyle(record ? ChatFormatting.GOLD : ChatFormatting.GRAY), false);
		}
		state = next;
		SlayerMobs.update();
	}

	/** Called for every game chat line while on SkyBlock. */
	public static void onChat(String text) {
		Matcher stored = STORED_XP.matcher(text);
		if (stored.matches() && lastQuest != null) {
			Meter meter = meter(typeOf(lastQuest));
			long value = Long.parseLong(stored.group(1).replace(",", ""));
			if (meter.stored >= 0 && value > meter.stored) {
				meter.lastGain = value - meter.stored;
			}
			meter.stored = value;
			save();
			return;
		}
		Matcher payout = PAYOUT.matcher(text);
		if (payout.matches() && TYPES.contains(payout.group(2))) {
			onPayout(payout.group(2), payout.group(1));
			return;
		}
		Matcher set = SET_DROP.matcher(text);
		if (set.matches() && TYPES.contains(set.group(1))) {
			Meter meter = meter(set.group(1));
			if (!set.group(2).equals(meter.item)) {
				meter.item = set.group(2);
				save();
			}
		}
	}

	/**
	 * The meter filled and gave you its drop: the meter starts over, and the drop gets a case opening from the
	 * slayer's RNG meter pool instead of the normal drop animation.
	 */
	private static void onPayout(String type, String item) {
		Meter meter = meter(type);
		meter.stored = 0;
		save();
		payoutItem = item;
		payoutMs = Util.getMillis();
		if (!KittyConfig.get().rngCase) {
			return;
		}
		DropAnimations.cancel(item);
		LootSource source = LootSource.slayer(type);
		DropChances.DropInfo info = DropChances.get(item);
		DropTier tier = source.contains(info) ? source.tier(info) : DropTier.RNGESUS;
		CaseOpening.open(source, item, tier, tier.color, source.contains(info) ? source.subtitle(info) : null,
				info != null ? info.id() : null);
	}

	/** Whether a drop of this item is the RNG meter payout that already got its case opening. */
	public static boolean isPayout(String item) {
		return KittyConfig.get().rngCase && item.equals(payoutItem) && Util.getMillis() - payoutMs < PAYOUT_MS;
	}

	/** Recent kill times for a boss tier, oldest first. */
	public static List<Long> killHistory(String bossTier) {
		return data.killHistory.getOrDefault(bossTier, List.of());
	}

	/** In the "<Slayer> RNG Meter" menu, the selected drop's lore says SELECTED. */
	private static void readSelected(Screen screen, String type) {
		if (!(screen instanceof AbstractContainerScreen<?> container)) {
			return;
		}
		for (Slot slot : container.getMenu().slots) {
			if (slot.container instanceof Inventory) {
				continue;
			}
			ItemStack stack = slot.getItem();
			ItemLore lore = stack.get(DataComponents.LORE);
			if (lore != null && lore.lines().stream().anyMatch(line -> line.getString().contains("SELECTED"))) {
				String name = SkyBlockState.clean(stack.getHoverName().getString());
				Meter meter = meter(type);
				if (!name.equals(meter.item)) {
					meter.item = name;
					save();
				}
				return;
			}
		}
	}

	private static void alert(Component title, Component subtitle, boolean spawn) {
		KittyConfig config = KittyConfig.get();
		if (!config.bossAlerts) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		client.gui.hud.setTimes(5, 30, 10);
		client.gui.hud.setTitle(title);
		client.gui.hud.setSubtitle(subtitle);
		if (config.sounds) {
			client.getSoundManager().play(spawn
					? SimpleSoundInstance.forUI(SoundEvents.WITHER_SPAWN, 1.4F, 0.4F)
					: SimpleSoundInstance.forUI(SoundEvents.PLAYER_LEVELUP, 1.2F, 0.6F));
		}
	}

	public static State state() {
		return state;
	}

	/** The active quest ("Voidgloom Seraph IV") or {@code null}. */
	public static String quest() {
		return quest;
	}

	/** Time since the boss spawned while fighting it, else -1. */
	public static long fightMs() {
		return state == State.BOSS ? Util.getMillis() - bossSpawnMs : -1;
	}

	public static long lastKillMs() {
		return lastKillMs;
	}

	public static Long bestKillMs(String bossTier) {
		return data.bestKillMs.get(bossTier);
	}

	/** "Voidgloom Seraph IV" to "Voidgloom Seraph". */
	public static String typeOf(String bossTier) {
		int space = bossTier.lastIndexOf(' ');
		return space > 0 ? bossTier.substring(0, space) : bossTier;
	}

	public static Meter meter(String type) {
		return data.meters.computeIfAbsent(type, t -> new Meter());
	}

	/** Meter XP needed for the selected drop, or {@code null} if unknown. */
	public static Long goal(String type, String item) {
		DropChances.DropInfo info = item != null ? DropChances.get(item) : null;
		return info != null ? info.slayerMeter().get(type) : null;
	}

	public static String formatTime(long ms) {
		return String.format(Locale.ROOT, "%d:%04.1f", ms / 60_000, (ms % 60_000) / 1000.0);
	}

	private static void load() {
		if (!Files.exists(FILE)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(FILE)) {
			Data loaded = GSON.fromJson(reader, Data.class);
			if (loaded != null) {
				data = loaded;
				if (data.meters == null) {
					data.meters = new HashMap<>();
				}
				if (data.bestKillMs == null) {
					data.bestKillMs = new HashMap<>();
				}
				if (data.killHistory == null) {
					data.killHistory = new HashMap<>();
				}
			}
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Couldn't read {}", FILE, e);
		}
	}

	private static void save() {
		if (Minecraft.getInstance().hasSingleplayerServer()) {
			return;
		}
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
