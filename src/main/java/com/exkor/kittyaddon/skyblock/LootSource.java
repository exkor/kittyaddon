package com.exkor.kittyaddon.skyblock;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import com.exkor.kittyaddon.animation.DropTier;

/**
 * Which loot pool a case opening rolls from: a Catacombs floor ("F1".."M7"), a Kuudra tier ("K1".."K5"), or a
 * slayer's RNG meter drops ("Revenant Horror").
 * {@code key} is {@code null} when the floor or tier couldn't be worked out.
 */
public record LootSource(Kind kind, String key) {
	public enum Kind { DUNGEON, KUUDRA, SLAYER }

	private static final String[] KUUDRA_TIERS = {"BASIC", "HOT", "BURNING", "FIERY", "INFERNAL"};

	public static LootSource dungeon(String floor) {
		return new LootSource(Kind.DUNGEON, floor);
	}

	public static LootSource kuudra(String tier) {
		return new LootSource(Kind.KUUDRA, tier);
	}

	/** A slayer's RNG meter drops; key is the slayer type, e.g. "Revenant Horror". */
	public static LootSource slayer(String type) {
		return new LootSource(Kind.SLAYER, type);
	}

	/** Parses "F7", "M7" or "K5" (for commands). */
	public static LootSource parse(String key) {
		return key.startsWith("K") ? kuudra(key) : dungeon(key);
	}

	public boolean isValid() {
		return key != null && switch (kind) {
			case DUNGEON -> DungeonLoot.isFloor(key);
			case KUUDRA -> KuudraLoot.isTier(key);
			case SLAYER -> Slayer.TYPES.contains(key);
		};
	}

	/**
	 * The chest's loot pool, mapping item name to a rarity weight: for dungeons the RNG meter score (higher is
	 * rarer), for Kuudra the chance per chest in percent (lower is rarer).
	 */
	public Map<String, ? extends Number> pool(String item) {
		return switch (kind) {
			case DUNGEON -> DungeonLoot.pool(key, item);
			case KUUDRA -> KuudraLoot.pool(key, item);
			case SLAYER -> slayerPool();
		};
	}

	/** Whether pool values are chances (higher is more common) rather than RNG meter scores. */
	public boolean poolIsChance() {
		return kind != Kind.DUNGEON;
	}

	/** The slayer's RNG meter drops with their best chance across its tiers. */
	private Map<String, Double> slayerPool() {
		Map<String, Double> pool = new HashMap<>();
		DropChances.all().forEach((name, info) -> {
			if (!name.startsWith("Enchanted Book (") && info.slayerMeter().containsKey(key)) {
				info.slayer().forEach((boss, chance) -> {
					if (Slayer.typeOf(boss).equals(key)) {
						pool.merge(name, chance, Math::max);
					}
				});
			}
		});
		return pool;
	}

	/** Whether the item is loot from this kind of chest (has an RNG meter score, or a Kuudra chest chance). */
	public boolean contains(DropChances.DropInfo info) {
		return info != null && switch (kind) {
			case DUNGEON -> info.meter() != null;
			case KUUDRA -> info.chest() != null;
			case SLAYER -> info.slayerMeter().containsKey(key);
		};
	}

	/** Higher is rarer: the RNG meter score for dungeons, 1 / chance for Kuudra. */
	public double rarity(DropChances.DropInfo info) {
		return switch (kind) {
			case DUNGEON -> info.meter();
			case KUUDRA -> 1000.0 / Math.max(info.chest(), 0.0001);
			case SLAYER -> info.slayerMeter().get(key);
		};
	}

	public DropTier tier(DropChances.DropInfo info) {
		return switch (kind) {
			case DUNGEON -> DropTier.fromMeterScore(info.meter());
			case KUUDRA -> DropTier.fromChance(info.chest());
			case SLAYER -> DropTier.fromChance(info.slayer().entrySet().stream()
					.filter(e -> Slayer.typeOf(e.getKey()).equals(key))
					.mapToDouble(Map.Entry::getValue).max().orElse(1.0));
		};
	}

	/** The odds line under the item. */
	public String subtitle(DropChances.DropInfo info) {
		return switch (kind) {
			case DUNGEON -> "RNG meter: " + String.format(Locale.ROOT, "%,d", info.meter()) + " score";
			case KUUDRA -> RareDropTracker.formatChance(info.chest()) + " per chest";
			case SLAYER -> "RNG meter: " + String.format(Locale.ROOT, "%,d", info.slayerMeter().get(key)) + " XP";
		};
	}

	/** Title above the case and reel. */
	public String title() {
		if (kind == Kind.KUUDRA) {
			return key != null ? "KUUDRA " + KUUDRA_TIERS[key.charAt(1) - '1'] + " CHEST" : "KUUDRA CHEST";
		}
		if (kind == Kind.SLAYER) {
			return key.toUpperCase(Locale.ROOT) + " RNG METER";
		}
		return key != null ? "CATACOMBS " + key + " CHEST" : "DUNGEON CHEST";
	}

	/** Short label for the case's emblem. */
	public String emblem() {
		if (key == null) {
			return "?";
		}
		return switch (kind) {
			case KUUDRA -> "T" + key.charAt(1);
			// Initials: "Revenant Horror" -> "RH"
			case SLAYER -> "" + key.charAt(0) + key.charAt(key.indexOf(' ') + 1);
			case DUNGEON -> key;
		};
	}
}
