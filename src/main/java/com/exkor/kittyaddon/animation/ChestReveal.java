package com.exkor.kittyaddon.animation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.skyblock.DropChances;
import com.exkor.kittyaddon.skyblock.DropLog;
import com.exkor.kittyaddon.skyblock.Prices;
import com.exkor.kittyaddon.skyblock.DungeonLoot;
import com.exkor.kittyaddon.skyblock.RareDropTracker;
import com.exkor.kittyaddon.skyblock.SkyBlockState;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * Hides a dungeon reward chest's contents behind a case opening. When a reward chest opens, its slots are
 * covered, the item to land on is picked from the contents (the most valuable by live price, or the rarest by
 * RNG meter score, depending on the CaseOpening PickBy setting), and the reel lands on it before the cover
 * lifts. The "RARE REWARD!" chat line is held back until then so it can't spoil it.
 */
public final class ChestReveal {
	/** Reward chest screen titles: "Bedrock", "Bedrock Chest", and the odd "Bedrock Chest Chest". */
	private static final Pattern CHEST_TITLE = Pattern.compile("^(Wood|Gold|Diamond|Emerald|Obsidian|Bedrock)(?: Chest){0,2}$");
	private static final int SETTLE_TICKS = 3;
	private static final int TIMEOUT_TICKS = 40;
	private static final long UNCOVER_MS = 300;
	/** How long after a reveal a late "RARE REWARD!" line is treated as already shown. */
	private static final long RECENT_MS = 60_000;

	/** WAITING for contents, SPINNING the reel, CELEBRATING the drop animation on top of the cover, then DONE. */
	private enum Phase { WAITING, SPINNING, CELEBRATING, DONE }

	private static Screen screen;
	private static String chestType;
	private static Phase phase = Phase.DONE;
	private static int ticks;
	private static int settledTicks;
	private static CaseOpening opening;
	private static String winner;
	private static long revealedMs;
	private static final List<Component> heldMessages = new ArrayList<>();

	private ChestReveal() {
	}

	public static void register() {
		ScreenEvents.AFTER_INIT.register((client, opened, width, height) -> {
			if (opened == screen || !(opened instanceof AbstractContainerScreen<?>) || !isEnabled(client)) {
				return;
			}
			var title = CHEST_TITLE.matcher(SkyBlockState.clean(opened.getTitle().getString()));
			if (!title.matches()) {
				return;
			}
			start(opened, title.group(1));
			// Closed before the contents loaded: nothing to reveal. Once spinning, the reel finishes on the HUD.
			ScreenEvents.remove(opened).register(closed -> {
				if (closed == screen && phase == Phase.WAITING) {
					finish();
				}
			});
			ScreenMouseEvents.allowMouseClick(opened).register((s, click) -> {
				if (s != screen || phase == Phase.DONE) {
					return true;
				}
				if (phase == Phase.CELEBRATING) {
					// Second click: straight to the loot
					DropAnimations.skip();
					finish();
				} else if (opening != null) {
					opening.skip();
				}
				return false;
			});
		});

		ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> {
			if (overlay || !RareDropTracker.isOwnReward(message)) {
				return true;
			}
			if (phase != Phase.DONE) {
				heldMessages.add(message);
				return false;
			}
			return true;
		});
	}

	private static boolean isEnabled(Minecraft client) {
		KittyConfig config = KittyConfig.get();
		if (!config.caseOpening || !config.hideChestRewards) {
			return false;
		}
		// Singleplayer too, so it can be tried with a chest renamed "Bedrock Chest"
		return SkyBlockState.isOnSkyBlock() || client.hasSingleplayerServer();
	}

	private static void start(Screen opened, String type) {
		finish();
		screen = opened;
		chestType = type;
		phase = Phase.WAITING;
		ticks = 0;
		settledTicks = 0;
		opening = null;
		winner = null;
	}

	/** Called every client tick. */
	public static void tick() {
		switch (phase) {
			case WAITING -> {
				ticks++;
				// Contents arrive a moment after the screen opens; wait until they've stopped changing
				if (hasContents()) {
					settledTicks++;
				}
				if (settledTicks >= SETTLE_TICKS) {
					pickWinner();
				} else if (ticks >= TIMEOUT_TICKS) {
					finish();
				}
			}
			case SPINNING -> {
				if (opening.hasLanded()) {
					phase = Phase.CELEBRATING;
				}
			}
			case CELEBRATING -> {
				// Keep the chest covered while the drop animation plays, so it isn't drawn over the chest window
				if (!DropAnimations.isPlaying()) {
					finish();
				}
			}
			case DONE -> {
			}
		}
	}

	private static boolean hasContents() {
		return chestSlots().stream().anyMatch(slot -> !slot.getItem().isEmpty());
	}

	private static List<Slot> chestSlots() {
		if (!(screen instanceof AbstractContainerScreen<?> container)) {
			return List.of();
		}
		return container.getMenu().slots.stream().filter(slot -> !(slot.container instanceof Inventory)).toList();
	}

	private record Candidate(String name, Component component, long meter, Double price) {
	}

	private static void pickWinner() {
		List<Candidate> candidates = new ArrayList<>();
		for (Slot slot : chestSlots()) {
			ItemStack stack = slot.getItem();
			if (stack.isEmpty()) {
				continue;
			}
			String name = lootName(stack);
			DropChances.DropInfo info = name != null ? DropChances.get(name) : null;
			if (info != null && info.meter() != null) {
				candidates.add(new Candidate(name, stack.getHoverName(), info.meter(), Prices.get(info.id())));
			}
		}

		if (candidates.isEmpty()) {
			// Nothing we know (e.g. only essence), so there's nothing to reveal
			finish();
			return;
		}

		// By price: the most valuable item, e.g. Necron's Handle (~390M) over an M7 fish (~215k) even though the
		// fish has the higher meter score. Falls back to rarity when no prices are loaded for these items.
		boolean byPrice = KittyConfig.get().casePick == KittyConfig.CasePick.PRICE
				&& candidates.stream().anyMatch(c -> c.price() != null);
		Comparator<Candidate> order = byPrice
				? Comparator.comparingDouble((Candidate c) -> c.price() != null ? c.price() : -1).thenComparingLong(Candidate::meter)
				: Comparator.comparingLong(Candidate::meter);
		Candidate best = candidates.stream().max(order).orElseThrow();
		String bestName = best.name();
		Component bestComponent = best.component();
		long bestScore = best.meter();

		DropTier tier = DropTier.fromMeterScore(bestScore);
		String subtitle = "RNG meter: " + String.format(Locale.ROOT, "%,d", bestScore) + " score";
		int color = RareDropTracker.findColor(bestComponent, SkyBlockState.clean(bestComponent.getString()), tier.color);
		winner = bestName;
		DropChances.DropInfo info = DropChances.get(bestName);
		DropLog.record(bestName, tier, "chest", info.chance(), bestScore, info.id());
		opening = CaseOpening.open(DungeonLoot.currentFloor(), bestName, tier, color, subtitle, DropChances.id(bestName));
		phase = Phase.SPINNING;
	}

	/** The loot table name for a chest item. Books are all "Enchanted Book", so their first lore line names them. */
	private static String lootName(ItemStack stack) {
		String name = SkyBlockState.clean(stack.getHoverName().getString());
		if (!name.equals("Enchanted Book")) {
			return name;
		}
		ItemLore lore = stack.get(DataComponents.LORE);
		if (lore == null) {
			return null;
		}
		return lore.lines().stream()
				.map(line -> SkyBlockState.clean(line.getString()))
				.filter(line -> !line.isEmpty())
				.findFirst()
				.map(book -> DropChances.get(book) != null ? book : "Enchanted Book (" + book + ")")
				.orElse(null);
	}

	private static void finish() {
		if (phase != Phase.DONE) {
			revealedMs = Util.getMillis();
		}
		phase = Phase.DONE;
		Minecraft client = Minecraft.getInstance();
		heldMessages.forEach(message -> client.gui.getChat().addServerSystemMessage(message));
		heldMessages.clear();
	}

	/** Whether a "RARE REWARD!" for this item was just covered by a chest reveal, so it shouldn't play again. */
	public static boolean recentlyRevealed(String item) {
		return item.equals(winner) && Util.getMillis() - revealedMs < RECENT_MS;
	}

	/** Covers the chest while it's being opened; drawn on top of the screen, under the reel. */
	public static void renderCover(Screen current, GuiGraphicsExtractor graphics) {
		if (current != screen) {
			return;
		}
		float alpha = 1F;
		if (phase == Phase.DONE) {
			alpha = 1F - Mth.clamp((Util.getMillis() - revealedMs) / (float) UNCOVER_MS, 0F, 1F);
			if (alpha <= 0F) {
				return;
			}
		}
		// Fully opaque while covered: at even 95% bright items showed through
		graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), (int) (alpha * 0xFF) << 24 | 0x0B0B0F);
		if (phase == Phase.WAITING) {
			String text = "Opening " + chestType + " Chest" + ".".repeat((int) (Util.getMillis() / 300 % 4));
			graphics.centeredText(Minecraft.getInstance().font, text, graphics.guiWidth() / 2, graphics.guiHeight() / 2, 0xFFB0B0B8);
		}
	}
}
