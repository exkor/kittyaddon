package com.exkor.kittyaddon.skyblock;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.exkor.kittyaddon.config.KittyConfig;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Garden pests: an alert with the plot when one spawns, how many are alive and where from the tab list, pests
 * outlined in the world, and the nearest one for the HUD arrow. Formats from SkyHanni.
 */
public final class Pests {
	/** "GROSS! A ൠ Pest has appeared in Plot - 4!", "... in The Barn!" (the pest icon may be any symbol). */
	private static final Pattern ONE = Pattern.compile("^\\w+! A .{0,2}\\s*Pest has appeared in (?:Plot - )?(.+)!$");
	/** "YUCK! 4 ൠ Pests have spawned in Plot - 14!". */
	private static final Pattern MANY = Pattern.compile("^\\w+! (\\d+) .{0,2}\\s*Pests? have spawned in (?:Plot - )?(.+)!$");
	/** Tab list pest widget: " Alive: 3" and " Plots: 4, 12, 13". */
	private static final Pattern ALIVE = Pattern.compile("^Alive: (\\d+)");
	private static final Pattern PLOTS = Pattern.compile("^Plots: (.+)");
	private static final List<String> NAMES = List.of("Beetle", "Cricket", "Earthworm", "Field Mouse", "Fly", "Locust", "Mite",
			"Mosquito", "Moth", "Rat", "Slug", "Praying Mantis", "Dragonfly", "Firefly", "Mantis");
	public static final int COLOR = 0x9BFF3B;
	private static final double RANGE = 64;

	private static int alive = -1;
	private static String plots;
	private static Set<Integer> pestIds = Set.of();
	private static LivingEntity nearest;

	private Pests() {
	}

	/** Called for every game chat line while on SkyBlock. */
	public static void onChat(String text) {
		if (text.contains(":") && !text.startsWith("GROSS") && !text.startsWith("YUCK") && !text.startsWith("EWW")) {
			// Player messages quoting the alert ("From [MVP+] X: GROSS! ...")
			return;
		}
		Matcher many = MANY.matcher(text);
		Matcher one = ONE.matcher(text);
		if (many.matches()) {
			alert(Integer.parseInt(many.group(1)), many.group(2));
		} else if (one.matches()) {
			alert(1, one.group(1));
		}
	}

	private static void alert(int count, String where) {
		KittyConfig config = KittyConfig.get();
		if (!config.pestHelper) {
			return;
		}
		String place = where.equals("The Barn") ? where : "Plot " + where;
		Minecraft client = Minecraft.getInstance();
		client.gui.hud.setTimes(3, 30, 8);
		client.gui.hud.setTitle(Component.literal(count > 1 ? count + " PESTS!" : "PEST!").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD));
		client.gui.hud.setSubtitle(Component.literal(place).withStyle(ChatFormatting.GRAY));
		if (config.sounds) {
			client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING.value(), 0.8F, 0.8F));
		}
	}

	/** Called a few times a second: the tab list widget and the pests around you. */
	public static void update() {
		Minecraft client = Minecraft.getInstance();
		if (!KittyConfig.get().pestHelper || !Garden.inGarden() || client.level == null || client.player == null) {
			alive = -1;
			plots = null;
			pestIds = Set.of();
			nearest = null;
			return;
		}
		alive = -1;
		plots = null;
		for (String line : Garden.tabLines()) {
			Matcher m;
			if ((m = ALIVE.matcher(line)).find()) {
				alive = Integer.parseInt(m.group(1));
			} else if ((m = PLOTS.matcher(line)).find()) {
				plots = m.group(1);
			}
		}

		Set<Integer> ids = new HashSet<>();
		LivingEntity closest = null;
		double closestDistance = Double.MAX_VALUE;
		for (Entity entity : client.level.entitiesForRendering()) {
			if (!(entity instanceof ArmorStand stand) || !stand.hasCustomName() || stand.distanceTo(client.player) > RANGE) {
				continue;
			}
			String name = SkyBlockState.clean(stand.getCustomName().getString());
			if (!name.contains("❤") || NAMES.stream().noneMatch(name::contains)) {
				continue;
			}
			LivingEntity mob = mobUnder(stand);
			if (mob == null) {
				continue;
			}
			ids.add(mob.getId());
			double distance = mob.distanceTo(client.player);
			if (distance < closestDistance) {
				closestDistance = distance;
				closest = mob;
			}
		}
		pestIds = ids;
		nearest = closest;
	}

	/** The mob a name tag belongs to: the nearest living entity just below it. */
	private static LivingEntity mobUnder(ArmorStand stand) {
		LivingEntity best = null;
		double bestDistance = Double.MAX_VALUE;
		for (Entity entity : Minecraft.getInstance().level.entitiesForRendering()) {
			if (!(entity instanceof LivingEntity living) || entity instanceof ArmorStand || entity instanceof Player) {
				continue;
			}
			double dx = entity.getX() - stand.getX();
			double dz = entity.getZ() - stand.getZ();
			double dy = stand.getY() - entity.getY();
			double horizontal = dx * dx + dz * dz;
			if (horizontal < 2.5 && dy > -1 && dy < 3 && horizontal + dy * dy < bestDistance) {
				best = living;
				bestDistance = horizontal + dy * dy;
			}
		}
		return best;
	}

	public static int outlineColor(Entity entity) {
		KittyConfig config = KittyConfig.get();
		return config.pestHelper && config.pestHighlight && pestIds.contains(entity.getId()) ? COLOR : -1;
	}

	/** Pests alive in the garden from the tab list, or -1 if it's not shown. */
	public static int alive() {
		return alive;
	}

	/** "4, 12, 13" or {@code null}. */
	public static String plots() {
		return plots;
	}

	/** The closest pest in render distance, or {@code null}. */
	public static Vec3 nearest() {
		return nearest != null && nearest.isAlive() ? nearest.position() : null;
	}

	public static int nearby() {
		return pestIds.size();
	}
}
