package com.exkor.kittyaddon;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import com.exkor.kittyaddon.animation.CaseOpening;
import com.exkor.kittyaddon.animation.DropAnimations;
import com.exkor.kittyaddon.animation.DropTier;
import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.skyblock.DropChances;
import com.exkor.kittyaddon.skyblock.FarmingTracker;
import com.exkor.kittyaddon.skyblock.DropLog;
import com.exkor.kittyaddon.gui.DropInventoryScreen;
import com.exkor.kittyaddon.gui.KillStatsScreen;
import com.exkor.kittyaddon.gui.SlayerCollectionScreen;
import com.exkor.kittyaddon.gui.TrophyFishScreen;
import com.exkor.kittyaddon.kitty.Kitty;
import com.exkor.kittyaddon.kitty.KittyData;
import com.exkor.kittyaddon.kitty.KittyScreen;
import com.exkor.kittyaddon.skyblock.LootSource;
import com.exkor.kittyaddon.skyblock.OverdueTracker;
import com.exkor.kittyaddon.skyblock.Prices;
import com.exkor.kittyaddon.skyblock.RareDropTracker;
import com.exkor.kittyaddon.skyblock.SeaCreatures;
import com.exkor.kittyaddon.skyblock.SkyBlockState;
import com.exkor.kittyaddon.skyblock.TrophyFish;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;

import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;

/**
 * /kittyaddon [config] — click GUI (also Right Shift).
 * /kittyaddon drops — drop inventory screen; "drops chat" / "drops all" print the history in chat.
 * /kittyaddon overdue — attempts since each rare drop vs. its odds.
 * /kittyaddon slayers — slayer drop collection.
 * /kittyaddon kills — slayer kill time stats.
 * /kittyaddon fishing — sea creatures caught, and catches since each rare one.
 * /kittyaddon trophy — trophy fish collection with Gold / Diamond pity.
 * /kittyaddon farming reset — starts a new farming session for the HUD.
 * /kittyaddon kitty — your cat's stats and wardrobe; "kitty name &lt;name&gt;" renames it, "kitty &lt;mood&gt;" previews a mood.
 * /kittyaddon testcatch [double] &lt;sea creature&gt; — previews a rare sea creature alert.
 * /kittyaddon testdrop [tier] [item name] — previews an animation tier.
 * /kittyaddon testcase [floor item] — previews a dungeon chest case opening.
 * /kittyaddon simulate &lt;chat line&gt; — runs a fake drop message through detection, using &amp; for color codes.
 */
final class KittyAddonCommand {
	private KittyAddonCommand() {
	}

	static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		dispatcher.register(literal("kittyaddon")
				.executes(KittyAddonCommand::openConfig)
				.then(literal("config").executes(KittyAddonCommand::openConfig))
				.then(literal("overdue").executes(KittyAddonCommand::overdue))
				.then(literal("fishing").executes(KittyAddonCommand::fishing))
				.then(literal("slayer").then(literal("reset").executes(ctx -> {
					com.exkor.kittyaddon.features.slayer.SlayerProfit.reset();
					ctx.getSource().sendFeedback(Component.literal("Slayer profit session reset").withStyle(ChatFormatting.GREEN));
					return 1;
				})))
				.then(literal("farming").then(literal("reset").executes(ctx -> {
					FarmingTracker.reset();
					ctx.getSource().sendFeedback(Component.literal("Farming session reset").withStyle(ChatFormatting.GREEN));
					return 1;
				})))
				.then(literal("kitty")
						.executes(ctx -> {
							KittyAddon.openNextTick(new KittyScreen());
							return 1;
						})
						.then(literal("name")
								.then(argument("name", StringArgumentType.greedyString())
										.executes(ctx -> {
											String name = StringArgumentType.getString(ctx, "name").strip();
											if (name.length() > 16) {
												ctx.getSource().sendError(Component.literal("Keep it to 16 characters"));
												return 0;
											}
											KittyData.get().name = name;
											KittyData.save();
											ctx.getSource().sendFeedback(Component.literal("Your cat is now called " + name + " ♥").withStyle(ChatFormatting.LIGHT_PURPLE));
											return 1;
										})))
						.then(argument("mood", StringArgumentType.word())
								.suggests((ctx, builder) -> SharedSuggestionProvider.suggest(new String[] {"happy", "wild", "pet", "sleep",
										"scared", "sad", "walk", "butterfly", "hungry", "levelup", "gift", "knock", "dead", "inquisitor", "kuudra", "medal"}, builder))
								.executes(ctx -> {
									if (!Kitty.preview(StringArgumentType.getString(ctx, "mood"))) {
										ctx.getSource().sendError(Component.literal("Moods: happy, wild, pet, sleep, scared, sad, walk, butterfly, hungry, levelup, gift, knock, dead, inquisitor, kuudra, medal"));
										return 0;
									}
									return 1;
								})))
				.then(literal("trophy").executes(ctx -> {
					KittyAddon.openNextTick(new TrophyFishScreen());
					return 1;
				}))
				.then(literal("testcatch")
						.executes(ctx -> testCatch(ctx, "Lord Jawbus"))
						.then(argument("creature", StringArgumentType.greedyString())
								.suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
										SeaCreatures.all().values().stream().filter(SeaCreatures.Creature::rare).map(SeaCreatures.Creature::name), builder))
								.executes(ctx -> testCatch(ctx, StringArgumentType.getString(ctx, "creature")))))
				.then(literal("kills").executes(ctx -> {
					KittyAddon.openNextTick(new KillStatsScreen());
					return 1;
				}))
				.then(literal("slayers").executes(ctx -> {
					KittyAddon.openNextTick(new SlayerCollectionScreen());
					return 1;
				}))
				.then(literal("drops")
						.executes(ctx -> {
							KittyAddon.openNextTick(new DropInventoryScreen());
							return 1;
						})
						.then(literal("chat").executes(ctx -> drops(ctx, false)))
						.then(literal("all").executes(ctx -> drops(ctx, true))))
				.then(literal("simulate")
						.then(argument("message", StringArgumentType.greedyString())
								.executes(KittyAddonCommand::simulate)))
				.then(literal("testcase")
						.executes(ctx -> testCase(ctx, "M7", "Necron's Handle"))
						.then(argument("floor", StringArgumentType.word())
								.suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
										new String[] {"F1", "F2", "F3", "F4", "F5", "F6", "F7", "M1", "M2", "M3", "M4", "M5", "M6", "M7",
												"K1", "K2", "K3", "K4", "K5"}, builder))
								.then(argument("item", StringArgumentType.greedyString())
										.executes(ctx -> testCase(ctx,
												StringArgumentType.getString(ctx, "floor").toUpperCase(Locale.ROOT),
												StringArgumentType.getString(ctx, "item"))))))
				.then(literal("testdrop")
						.executes(ctx -> test(ctx, DropTier.RARE, null))
						.then(argument("tier", StringArgumentType.word())
								.suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
										Arrays.stream(DropTier.values()).map(t -> t.name().toLowerCase(Locale.ROOT)), builder))
								.executes(ctx -> test(ctx, parseTier(ctx), null))
								.then(argument("item", StringArgumentType.greedyString())
										.executes(ctx -> test(ctx, parseTier(ctx), StringArgumentType.getString(ctx, "item")))))));
	}

	/** Feeds a fake chat line (§ codes allowed) through the real drop detection, e.g. "RARE DROP! §5Judgement Core". */
	private static int simulate(CommandContext<FabricClientCommandSource> ctx) {
		String message = StringArgumentType.getString(ctx, "message").replace('&', '§');
		if (!RareDropTracker.simulate(Component.literal(message)) && !TrophyFish.handle(SkyBlockState.clean(message), true)) {
			ctx.getSource().sendError(Component.literal("Not recognised as a drop message"));
			return 0;
		}
		return 1;
	}

	private static int openConfig(CommandContext<FabricClientCommandSource> ctx) {
		KittyAddon.openNextTick(new com.exkor.kittyaddon.menu.KittyMenuScreen());
		return 1;
	}

	/** Your rare drop history: totals, the luckiest drop, and the most recent drops. */
	private static int drops(CommandContext<FabricClientCommandSource> ctx, boolean all) {
		List<DropLog.Entry> entries = DropLog.read();
		FabricClientCommandSource source = ctx.getSource();
		if (entries.isEmpty()) {
			source.sendFeedback(Component.literal("No drops logged yet. Go get some!").withStyle(ChatFormatting.GRAY));
			return 1;
		}

		double total = entries.stream().mapToDouble(e -> e.price() != null ? e.price() : 0).sum();
		source.sendFeedback(Component.literal("KittyAddon drop log: ").withStyle(ChatFormatting.GOLD)
				.append(Component.literal(entries.size() + " drops, worth ~" + Prices.formatCoins(total) + " coins").withStyle(ChatFormatting.YELLOW)));

		// Luckiest: lowest chance among mob/crop drops (crops scaled like their tier), else highest RNG meter score
		entries.stream()
				.filter(e -> e.chance() != null && !"chest".equals(e.source()))
				.min(Comparator.comparingDouble(e -> "crop".equals(e.source()) ? e.chance() * KittyConfig.get().cropMultiplier : e.chance()))
				.ifPresent(e -> source.sendFeedback(Component.literal(" Luckiest drop: ").withStyle(ChatFormatting.GRAY)
						.append(entryLine(e))));
		entries.stream()
				.filter(e -> e.meter() != null && "chest".equals(e.source()))
				.max(Comparator.comparingLong(DropLog.Entry::meter))
				.ifPresent(e -> source.sendFeedback(Component.literal(" Best chest: ").withStyle(ChatFormatting.GRAY)
						.append(entryLine(e))));

		int shown = all ? entries.size() : Math.min(10, entries.size());
		source.sendFeedback(Component.literal(all ? " All drops:" : " Last " + shown + " (/kittyaddon drops all for everything, /kittyaddon drops for the inventory):")
				.withStyle(ChatFormatting.GRAY));
		for (int i = entries.size() - 1; i >= entries.size() - shown; i--) {
			DropLog.Entry e = entries.get(i);
			String date = LocalDateTime.ofInstant(Instant.parse(e.time()), ZoneId.systemDefault()).format(DATE);
			source.sendFeedback(Component.literal("  " + date + "  ").withStyle(ChatFormatting.DARK_GRAY).append(entryLine(e)));
		}
		return 1;
	}

	/** Every item with attempts counted since its last drop, most overdue first. */
	private static int overdue(CommandContext<FabricClientCommandSource> ctx) {
		List<OverdueTracker.Row> rows = OverdueTracker.all();
		FabricClientCommandSource source = ctx.getSource();
		if (rows.isEmpty()) {
			source.sendFeedback(Component.literal("Nothing tracked yet: slayer bosses, dungeon and Kuudra runs, and crops in the Garden count automatically.")
					.withStyle(ChatFormatting.GRAY));
			return 1;
		}
		source.sendFeedback(Component.literal("KittyAddon overdue tracker:").withStyle(ChatFormatting.GOLD));
		for (OverdueTracker.Row row : rows.subList(0, Math.min(15, rows.size()))) {
			var line = Component.literal(" " + row.item() + " ").withStyle(ChatFormatting.WHITE);
			if (row.expected() != null) {
				double ratio = row.ratio();
				ChatFormatting color = ratio >= 2 ? ChatFormatting.RED : ratio >= 1 ? ChatFormatting.YELLOW : ChatFormatting.GREEN;
				line.append(Component.literal(String.format(Locale.ROOT, "%,d / %,d (%.2fx)", row.attempts(), Math.round(row.expected()), ratio))
						.withStyle(color));
			} else {
				line.append(Component.literal(String.format(Locale.ROOT, "%,d %s", row.attempts(), row.unit())).withStyle(ChatFormatting.GRAY));
			}
			source.sendFeedback(line);
		}
		return 1;
	}

	/** Sea creatures you've caught, rare ones with catches since your last. */
	private static int fishing(CommandContext<FabricClientCommandSource> ctx) {
		FabricClientCommandSource source = ctx.getSource();
		List<SeaCreatures.Creature> caught = SeaCreatures.all().values().stream()
				.filter(c -> OverdueTracker.caught(c.name()) > 0 || c.rare() && OverdueTracker.sinceLast(c.name()) != null)
				.sorted(Comparator.comparingInt(SeaCreatures.Creature::rarityIndex).reversed()
						.thenComparing(Comparator.comparingInt((SeaCreatures.Creature c) -> OverdueTracker.caught(c.name())).reversed()))
				.toList();
		if (caught.isEmpty()) {
			source.sendFeedback(Component.literal("No sea creatures caught yet. Catches are counted on SkyBlock.").withStyle(ChatFormatting.GRAY));
			return 1;
		}
		int total = caught.stream().mapToInt(c -> OverdueTracker.caught(c.name())).sum();
		source.sendFeedback(Component.literal("KittyAddon fishing: ").withStyle(ChatFormatting.GOLD)
				.append(Component.literal(String.format(Locale.ROOT, "%,d sea creatures caught", total)).withStyle(ChatFormatting.YELLOW)));
		for (SeaCreatures.Creature c : caught.subList(0, Math.min(15, caught.size()))) {
			var line = Component.literal(" " + c.name()).withColor(c.color())
					.append(Component.literal(String.format(Locale.ROOT, " x%,d", OverdueTracker.caught(c.name()))).withStyle(ChatFormatting.WHITE));
			Integer since = c.rare() ? OverdueTracker.sinceLast(c.name()) : null;
			if (since != null) {
				line.append(Component.literal(String.format(Locale.ROOT, "  %,d catches since your last", since)).withStyle(ChatFormatting.GRAY));
			}
			source.sendFeedback(line);
		}
		return 1;
	}

	/** Plays a rare sea creature alert, e.g. "/kittyaddon testcatch double Thunder". */
	private static int testCatch(CommandContext<FabricClientCommandSource> ctx, String input) {
		boolean doubleHook = input.startsWith("double ");
		String name = doubleHook ? input.substring(7) : input;
		if (!SeaCreatures.simulate(name, doubleHook)) {
			ctx.getSource().sendError(Component.literal("Unknown sea creature " + name));
			return 0;
		}
		return 1;
	}

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d HH:mm", Locale.ROOT);

	private static Component entryLine(DropLog.Entry e) {
		var line = Component.literal(e.item()).withColor(e.tier().color);
		if (e.chance() != null && !"chest".equals(e.source())) {
			line.append(Component.literal(" " + RareDropTracker.formatChance(e.chance()) + ("crop".equals(e.source()) ? " per crop" : ""))
					.withStyle(ChatFormatting.GRAY));
		} else if (e.meter() != null) {
			line.append(Component.literal(" meter " + String.format(Locale.ROOT, "%,d", e.meter())).withStyle(ChatFormatting.GRAY));
		}
		if (e.price() != null) {
			line.append(Component.literal(" ~" + Prices.formatCoins(e.price())).withStyle(ChatFormatting.GOLD));
		}
		return line;
	}

	/** Runs a case opening for a floor that lands on the given item, e.g. "/kittyaddon testcase M7 Dark Claymore". */
	private static int testCase(CommandContext<FabricClientCommandSource> ctx, String key, String item) {
		LootSource source = LootSource.parse(key);
		if (!source.isValid()) {
			ctx.getSource().sendError(Component.literal("Unknown floor " + key + ", use F1-F7, M1-M7 or K1-K5 (Kuudra)"));
			return 0;
		}
		DropChances.DropInfo info = DropChances.get(item);
		boolean known = source.contains(info);
		DropTier tier = known ? source.tier(info) : DropTier.RARE;
		CaseOpening.open(source, item, tier, tier.color, known ? source.subtitle(info) : null, DropChances.id(item));
		return 1;
	}

	private static DropTier parseTier(CommandContext<FabricClientCommandSource> ctx) {
		String name = StringArgumentType.getString(ctx, "tier").toUpperCase(Locale.ROOT);
		try {
			return DropTier.valueOf(name);
		} catch (IllegalArgumentException e) {
			return DropTier.RARE;
		}
	}

	private static int test(CommandContext<FabricClientCommandSource> ctx, DropTier tier, String item) {
		String name = item != null ? item : switch (tier) {
			case RARE -> "Foul Flesh";
			case VERY_RARE -> "Shard of the Shredded";
			case CRAZY_RARE -> "Overflux Capacitor";
			case RNGESUS -> "Judgement Core";
		};
		ChatFormatting rarity = switch (tier) {
			case RARE -> ChatFormatting.BLUE;
			case VERY_RARE -> ChatFormatting.DARK_PURPLE;
			case CRAZY_RARE -> ChatFormatting.GOLD;
			case RNGESUS -> ChatFormatting.LIGHT_PURPLE;
		};
		DropAnimations.play(tier, name, TextColor.fromLegacyFormat(rarity).getValue(), null, DropChances.id(name));
		ctx.getSource().sendFeedback(Component.literal("Playing " + tier.name().toLowerCase(Locale.ROOT) + " animation").withStyle(ChatFormatting.GRAY));
		return 1;
	}
}
