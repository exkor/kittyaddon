package com.exkor.kittyaddon.skyblock;

import java.util.Locale;
import java.util.Map;

import com.exkor.kittyaddon.animation.DropTier;

/**
 * Which loot pool a reward chest rolls from: a Catacombs floor ("F1".."M7") or a Kuudra tier ("K1".."K5").
 * {@code key} is {@code null} when the floor or tier couldn't be worked out.
 */
public record LootSource(Kind kind, String key) {
	public enum Kind { DUNGEON, KUUDRA }

	private static final String[] KUUDRA_TIERS = {"BASIC", "HOT", "BURNING", "FIERY", "INFERNAL"};

	public static LootSource dungeon(String floor) {
		return new LootSource(Kind.DUNGEON, floor);
	}

	public static LootSource kuudra(String tier) {
		return new LootSource(Kind.KUUDRA, tier);
	}

	/** Parses "F7", "M7" or "K5" (for commands). */
	public static LootSource parse(String key) {
		return key.startsWith("K") ? kuudra(key) : dungeon(key);
	}

	public boolean isValid() {
		return key != null && (kind == Kind.DUNGEON ? DungeonLoot.isFloor(key) : KuudraLoot.isTier(key));
	}

	/**
	 * The chest's loot pool, mapping item name to a rarity weight: for dungeons the RNG meter score (higher is
	 * rarer), for Kuudra the chance per chest in percent (lower is rarer).
	 */
	public Map<String, ? extends Number> pool(String item) {
		return kind == Kind.DUNGEON ? DungeonLoot.pool(key, item) : KuudraLoot.pool(key, item);
	}

	/** Whether the item is loot from this kind of chest (has an RNG meter score, or a Kuudra chest chance). */
	public boolean contains(DropChances.DropInfo info) {
		return info != null && (kind == Kind.DUNGEON ? info.meter() != null : info.chest() != null);
	}

	/** Higher is rarer: the RNG meter score for dungeons, 1 / chance for Kuudra. */
	public double rarity(DropChances.DropInfo info) {
		return kind == Kind.DUNGEON ? info.meter() : 1000.0 / Math.max(info.chest(), 0.0001);
	}

	public DropTier tier(DropChances.DropInfo info) {
		return kind == Kind.DUNGEON ? DropTier.fromMeterScore(info.meter()) : DropTier.fromChance(info.chest());
	}

	/** The odds line under the item. */
	public String subtitle(DropChances.DropInfo info) {
		return kind == Kind.DUNGEON
				? "RNG meter: " + String.format(Locale.ROOT, "%,d", info.meter()) + " score"
				: RareDropTracker.formatChance(info.chest()) + " per chest";
	}

	/** Title above the case and reel. */
	public String title() {
		if (kind == Kind.KUUDRA) {
			return key != null ? "KUUDRA " + KUUDRA_TIERS[key.charAt(1) - '1'] + " CHEST" : "KUUDRA CHEST";
		}
		return key != null ? "CATACOMBS " + key + " CHEST" : "DUNGEON CHEST";
	}

	/** Short label for the case's emblem. */
	public String emblem() {
		if (key == null) {
			return "?";
		}
		return kind == Kind.KUUDRA ? "T" + key.charAt(1) : key;
	}
}
