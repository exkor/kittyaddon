package com.exkor.kittyaddon;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

import java.util.Arrays;
import java.util.Locale;

import com.exkor.kittyaddon.animation.CaseOpening;
import com.exkor.kittyaddon.animation.DropAnimations;
import com.exkor.kittyaddon.animation.DropTier;
import com.exkor.kittyaddon.skyblock.DropChances;
import com.exkor.kittyaddon.skyblock.DungeonLoot;
import com.exkor.kittyaddon.skyblock.RareDropTracker;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;

import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;

/**
 * /kittyaddon testdrop [tier] [item name] — previews an animation tier.
 * /kittyaddon testcase [floor item] — previews a dungeon chest case opening.
 * /kittyaddon simulate &lt;chat line&gt; — runs a fake drop message through detection, using &amp; for color codes.
 */
final class KittyAddonCommand {
	private KittyAddonCommand() {
	}

	static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		dispatcher.register(literal("kittyaddon")
				.then(literal("simulate")
						.then(argument("message", StringArgumentType.greedyString())
								.executes(KittyAddonCommand::simulate)))
				.then(literal("testcase")
						.executes(ctx -> testCase(ctx, "M7", "Necron's Handle"))
						.then(argument("floor", StringArgumentType.word())
								.suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
										new String[] {"F1", "F2", "F3", "F4", "F5", "F6", "F7", "M1", "M2", "M3", "M4", "M5", "M6", "M7"}, builder))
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
		if (!RareDropTracker.handle(Component.literal(message))) {
			ctx.getSource().sendError(Component.literal("Not recognised as a drop message"));
			return 0;
		}
		return 1;
	}

	/** Runs a case opening for a floor that lands on the given item, e.g. "/kittyaddon testcase M7 Dark Claymore". */
	private static int testCase(CommandContext<FabricClientCommandSource> ctx, String floor, String item) {
		if (!DungeonLoot.isFloor(floor)) {
			ctx.getSource().sendError(Component.literal("Unknown floor " + floor + ", use F1-F7 or M1-M7"));
			return 0;
		}
		DropChances.DropInfo info = DropChances.get(item);
		DropTier tier = info != null && info.meter() != null ? DropTier.fromMeterScore(info.meter()) : DropTier.RARE;
		String subtitle = info != null && info.meter() != null
				? "RNG meter: " + String.format(Locale.ROOT, "%,d", info.meter()) + " score"
				: null;
		CaseOpening.open(floor, item, tier, tier.color, subtitle, DropChances.id(item));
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
		DropAnimations.play(tier, name, rarity.getColor(), null, DropChances.id(name));
		ctx.getSource().sendFeedback(Component.literal("Playing " + tier.name().toLowerCase(Locale.ROOT) + " animation").withStyle(ChatFormatting.GRAY));
		return 1;
	}
}
