package com.exkor.kittyaddon.skyblock;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.exkor.kittyaddon.KittyAddon;
import com.exkor.kittyaddon.animation.CaseOpening;
import com.exkor.kittyaddon.animation.ChestReveal;
import com.exkor.kittyaddon.animation.DropAnimations;
import com.exkor.kittyaddon.animation.DropTier;
import com.exkor.kittyaddon.config.KittyConfig;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

/** Detects Hypixel rare drop and dungeon chest reward chat messages and triggers the matching animation. */
public final class RareDropTracker {
	/**
	 * Matches e.g. "RARE DROP! Foul Flesh (+120% ✯ Magic Find)", "VERY RARE DROP!  (Mana Steal I) (+40% ✯ Magic Find)",
	 * "VERY RARE CROP! Burrowing Spores" and "PET DROP! EPIC Slug (+1300☘)". Slayer drops wrap the item in parentheses,
	 * sometimes with a count: "(17x Glowstone Distillate)".
	 */
	private static final Pattern DROP = Pattern.compile(
			"^(RARE|VERY RARE|CRAZY RARE|INSANE|PRAY TO RNGESUS|PET) (?:DROP|CROP)!\\s+"
					+ "(?:(?<rarity>COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHIC)\\s+)?"
					+ "(?:\\((?:\\d+x\\s+)?(?<wrapped>.+?)\\)|(?:\\(\\d+x\\)\\s+)?(?<plain>.+?))"
					+ "(?:\\s+\\(\\+[^)]*\\))?$");

	private static final Pattern TRAILING_NOTE = Pattern.compile("\\s+\\([^)]*\\)$");

	/** Farming drops: "RARE DROP! You dropped 24x Enchanted Sugar!" */
	private static final Pattern YOU_DROPPED = Pattern.compile("^You dropped (?:\\d+x\\s+)?(.+?)!?$");
	private static final Pattern COUNT = Pattern.compile("^\\d+x\\s+");
	private static final Pattern TRAILING_COUNT = Pattern.compile("\\s+x\\d+$");
	/** "Enchanted Book (Blessing 6)": Hypixel writes the level as a number, the drop data as a roman numeral. */
	private static final Pattern BOOK = Pattern.compile("^Enchanted Book \\((.+?) (\\d+)\\)");
	private static final String[] ROMAN = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};

	/** Someone else's chest loot: "RARE REWARD! [MVP+] Name found a Necron's Handle in their Bedrock Chest!" Ignored. */
	private static final Pattern OTHERS_REWARD = Pattern.compile("^RARE REWARD! .+? found an? .+ in their .+ Chest!$");

	/** Our own dungeon/Kuudra chest loot when opening a chest, e.g. "RARE REWARD! Necron's Handle". */
	private static final Pattern REWARD = Pattern.compile("^RARE REWARD!\\s+(?:\\(?\\d+x\\)?\\s+)?(?<item>.+)$");

	private static String lastDrop;
	/** Set while /kittyaddon simulate runs, so fake drops aren't logged. */
	private static boolean simulating;

	private RareDropTracker() {
	}

	public static void onGameMessage(Component message, boolean overlay) {
		if (overlay || !SkyBlockState.isOnSkyBlock()) {
			return;
		}
		String text = SkyBlockState.clean(message.getString());
		OverdueTracker.onChat(text);
		Slayer.onChat(text);
		SeaCreatures.onChat(text);
		TrophyFish.onChat(text);
		Pests.onChat(text);
		handle(message);
	}

	/** Runs a message through drop detection. Returns whether it was a drop message. */
	public static boolean handle(Component message) {
		String text = SkyBlockState.clean(message.getString());

		Matcher drop = DROP.matcher(text);
		if (drop.matches()) {
			String item = itemName(drop.group("wrapped") != null ? drop.group("wrapped") : drop.group("plain"));
			// Pet rarities have very different odds, so look up "LEGENDARY Ender Dragon" before "Ender Dragon"
			String rarity = drop.group("rarity");
			String key = rarity != null && DropChances.get(rarity + " " + item) != null ? rarity + " " + item : item;
			play(message, item, key, DropTier.fromPrefix(drop.group(1)), false);
			return true;
		}

		if (OTHERS_REWARD.matcher(text).matches()) {
			return false;
		}

		Matcher reward = REWARD.matcher(text);
		if (reward.matches()) {
			String item = reward.group("item");
			// Already shown by the chest's case opening
			if (!ChestReveal.recentlyRevealed(item)) {
				play(message, item, item, DropTier.RARE, true);
			}
			return true;
		}
		return false;
	}

	/**
	 * Just the item from a drop message's text: no "You dropped 24x ...!", no count, and none of the notes after it
	 * like "(+151.4)" (farming fortune), "(automatically donated)" or "(Armor Set Bonus)", nor a count after it
	 * ("x6"). Names that really end in brackets are kept: known items, and enchanted books with their enchant.
	 */
	static String itemName(String raw) {
		String item = raw.trim();
		Matcher dropped = YOU_DROPPED.matcher(item);
		if (dropped.matches()) {
			item = dropped.group(1);
		}
		item = COUNT.matcher(item).replaceFirst("");
		Matcher book = BOOK.matcher(item);
		if (book.find()) {
			// The enchant is the item, so it's kept even when the drop data doesn't know it
			int level = Integer.parseInt(book.group(2));
			return "Enchanted Book (" + book.group(1) + " " + (level < ROMAN.length ? ROMAN[level] : book.group(2)) + ")";
		}
		while (DropChances.get(item) == null) {
			Matcher note = TRAILING_NOTE.matcher(item);
			if (!note.find() || note.start() == 0) {
				break;
			}
			item = item.substring(0, note.start());
		}
		// "Compacted Moonflower x6"
		return TRAILING_COUNT.matcher(item).replaceFirst("");
	}

	/** Runs a fake message through detection without logging it. */
	public static boolean simulate(Component message) {
		simulating = true;
		try {
			return handle(message);
		} finally {
			simulating = false;
		}
	}

	/** Whether this is a "RARE REWARD!" line for our own chest. */
	public static boolean isOwnReward(Component message) {
		String text = SkyBlockState.clean(message.getString());
		return !OTHERS_REWARD.matcher(text).matches() && REWARD.matcher(text).matches();
	}

	/**
	 * Picks the tier from real odds where known: the drop chance for mob drops, the RNG meter score for chest
	 * loot (some items, like Necron's Handle, are both). Hypixel's prefix is only a fallback.
	 */
	private static void play(Component message, String item, String key, DropTier fallback, boolean chest) {
		DropChances.DropInfo info = DropChances.get(key);
		Double chance = info != null ? info.chance() : null;
		Long meter = info != null ? info.meter() : null;
		boolean useMeter = meter != null && (chest || chance == null);

		DropTier tier = fallback;
		String subtitle = null;
		if (useMeter) {
			tier = DropTier.fromMeterScore(meter);
			subtitle = "RNG meter: " + String.format(Locale.ROOT, "%,d", meter) + " score";
		} else if (chance != null && info.crop()) {
			tier = DropTier.fromCropChance(chance);
			subtitle = formatChance(chance) + " per crop";
		} else if (chance != null) {
			tier = DropTier.fromChance(chance);
			subtitle = formatChance(chance) + " drop chance";
		}

		lastDrop = item;
		KittyAddon.LOGGER.info("{} drop: {} ({})", tier, item, subtitle);
		int color = findColor(message, item, tier.color);
		String priceId = info != null ? info.id() : null;
		if (!simulating) {
			OverdueTracker.onDrop(item);
			String source = chest ? "chest" : info != null && info.crop() ? "crop" : !key.equals(item) ? "pet" : "drop";
			DropLog.record(item, tier, source, chance, meter, priceId);
			com.exkor.kittyaddon.features.slayer.SlayerProfit.onDrop(item, priceId);
		}
		if (info != null && info.crop() && !KittyConfig.get().cropAnimations) {
			return;
		}
		// The RNG meter payout already played a case opening for this drop
		if (Slayer.isPayout(item)) {
			return;
		}
		if (chest && meter != null && KittyConfig.get().caseOpening) {
			// Dungeon chest loot gets a case opening that lands on the item, then the drop animation
			CaseOpening.open(LootSource.dungeon(DungeonLoot.currentFloor()), item, tier, color, subtitle, priceId);
		} else {
			DropAnimations.play(tier, item, color, subtitle, priceId);
		}
	}

	public static String formatChance(double percent) {
		String number = new BigDecimal(percent).round(new MathContext(3)).stripTrailingZeros().toPlainString();
		if (percent >= 1) {
			return number + "%";
		}
		return number + "% (1 in " + String.format(Locale.ROOT, "%,d", Math.round(100 / percent)) + ")";
	}

	/**
	 * Finds the color Hypixel used for the item name, which is its rarity color. Handles both
	 * component styles and legacy § codes embedded in the text.
	 */
	public static int findColor(Component message, String item, int fallback) {
		String plain = ChatFormatting.stripFormatting(message.getString());
		int itemStart = plain == null ? -1 : plain.indexOf(item, Math.max(plain.indexOf('!'), 0));
		if (itemStart < 0) {
			return fallback;
		}

		int[] seen = {0};
		Optional<Integer> color = message.visit((FormattedText.StyledContentConsumer<Integer>) (style, text) -> {
			Integer current = style.getColor() == null ? null : style.getColor().getValue();
			for (int i = 0; i < text.length(); i++) {
				char c = text.charAt(i);
				if (c == '§' && i + 1 < text.length()) {
					ChatFormatting format = ChatFormatting.getByCode(text.charAt(++i));
					TextColor legacy = format != null ? TextColor.fromLegacyFormat(format) : null;
					if (legacy != null) {
						current = legacy.getValue();
					}
					continue;
				}
				if (seen[0]++ == itemStart) {
					return Optional.ofNullable(current);
				}
			}
			return Optional.empty();
		}, Style.EMPTY);

		return color.orElse(fallback);
	}

	public static String getLastDrop() {
		return lastDrop;
	}
}
