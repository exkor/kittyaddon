package com.exkor.kittyaddon.skyblock;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/**
 * Tracks SkyBlock state by reading the sidebar scoreboard. Hypixel renders each sidebar
 * line through a team prefix/suffix, so lines are rebuilt via {@link PlayerTeam#formatNameForTeam}.
 */
public final class SkyBlockState {
	private static boolean onSkyBlock;
	private static String area = "";
	/** Active slayer quest boss and tier from the sidebar, e.g. "Voidgloom Seraph IV", or {@code null}. */
	private static String slayerQuest;
	/** The line under the quest's boss: "Slay the boss!", "Boss slain!" or the kill/XP progress. */
	private static String slayerStatus;
	private static List<String> sidebar = List.of();

	private SkyBlockState() {
	}

	public static void update(Minecraft client) {
		if (client.level == null) {
			reset();
			return;
		}

		Scoreboard scoreboard = client.level.getScoreboard();
		Objective objective = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (objective == null) {
			reset();
			return;
		}

		String title = clean(objective.getDisplayName().getString());
		onSkyBlock = title.contains("SKYBLOCK") || title.contains("SKIBLOCK");

		List<String> lines = new ArrayList<>();
		scoreboard.listPlayerScores(objective).stream()
				.filter(entry -> !entry.isHidden())
				.sorted(Comparator.comparingInt(PlayerScoreEntry::value).reversed())
				.forEach(entry -> {
					PlayerTeam team = scoreboard.getPlayersTeam(entry.owner());
					lines.add(clean(PlayerTeam.formatNameForTeam(team, entry.ownerName()).getString()));
				});
		sidebar = List.copyOf(lines);

		slayerQuest = null;
		slayerStatus = null;
		int quest = lines.indexOf("Slayer Quest");
		if (quest >= 0 && quest + 1 < lines.size()) {
			slayerQuest = lines.get(quest + 1);
			slayerStatus = quest + 2 < lines.size() ? lines.get(quest + 2) : null;
		}

		area = "";
		for (String line : lines) {
			// ⏣ marks the location line; ф is used in the Rift
			if (line.contains("⏣") || line.contains("ф")) {
				area = line.replace("⏣", "").replace("ф", "").strip();
				break;
			}
		}
	}

	private static void reset() {
		onSkyBlock = false;
		slayerQuest = null;
		slayerStatus = null;
		area = "";
		sidebar = List.of();
	}

	/** Strips § formatting codes and the emoji/zero-width padding Hypixel uses to keep sidebar lines unique. */
	public static String clean(String text) {
		String stripped = ChatFormatting.stripFormatting(text);
		return stripped == null ? "" : stripped.replaceAll("[\\p{Cs}\\p{Cf}]", "").strip();
	}

	public static boolean isOnSkyBlock() {
		return onSkyBlock;
	}

	public static String getSlayerStatus() {
		return slayerStatus;
	}

	public static String getSlayerQuest() {
		return slayerQuest;
	}

	public static String getArea() {
		return area;
	}

	public static List<String> getSidebar() {
		return sidebar;
	}
}
