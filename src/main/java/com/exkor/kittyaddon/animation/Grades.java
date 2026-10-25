package com.exkor.kittyaddon.animation;

import com.exkor.kittyaddon.skyblock.DropChances;
import com.exkor.kittyaddon.skyblock.Prices;

/** CS:GO grade colors and names for drop tiers, plus the gold "rare special" grade for very valuable loot. */
public final class Grades {
	public static final int BLUE = 0x4B69FF;
	public static final int PURPLE = 0x8847FF;
	public static final int PINK = 0xD32CE6;
	public static final int RED = 0xEB4B4B;
	public static final int GOLD = 0xFFC233;
	/** Gold is for loot worth 100M+, or the very rarest by meter when prices aren't loaded. */
	private static final double GOLD_PRICE = 100_000_000;
	private static final long GOLD_METER = 800_000;

	private Grades() {
	}

	public static int color(DropTier tier) {
		return switch (tier) {
			case RARE -> BLUE;
			case VERY_RARE -> PURPLE;
			case CRAZY_RARE -> PINK;
			case RNGESUS -> RED;
		};
	}

	public static String name(DropTier tier) {
		return switch (tier) {
			case RARE -> "Mil-Spec Grade";
			case VERY_RARE -> "Restricted";
			case CRAZY_RARE -> "Classified";
			case RNGESUS -> "Covert";
		};
	}

	public static final String GOLD_NAME = "★ Rare Special Item";

	public static boolean isGold(String item) {
		DropChances.DropInfo info = DropChances.get(item);
		if (info == null) {
			return false;
		}
		Double price = Prices.get(info.id());
		if (price != null) {
			return price >= GOLD_PRICE;
		}
		return info.meter() != null && info.meter() >= GOLD_METER;
	}
}
