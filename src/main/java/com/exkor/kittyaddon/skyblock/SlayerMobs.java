package com.exkor.kittyaddon.skyblock;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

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

/**
 * Finds your slayer boss and nearby slayer minibosses from Hypixel's name tag armor stands, for the glowing
 * outline (MinecraftMixin and EntityMixin) and miniboss spawn alerts. Your boss has a "Spawned by: <you>" tag
 * above it; minibosses have their name in theirs.
 */
public final class SlayerMobs {
	/** Miniboss names per slayer, from SkyHanni's SlayerMiniBossType. */
	private static final List<String> MINIBOSSES = List.of("Revenant Sycophant", "Revenant Champion", "Deformed Revenant",
			"Atoned Champion", "Atoned Revenant", "Tarantula Vermin", "Tarantula Beast", "Mutant Tarantula",
			"Primordial Jockey", "Primordial Viscount", "Pack Enforcer", "Sven Follower", "Sven Alpha", "Voidling Devotee",
			"Voidling Radical", "Voidcrazed Maniac", "Flare Demon", "Kindleheart Demon", "Burningsoul Demon");
	public static final int BOSS_COLOR = 0xFF4FA3;
	public static final int MINIBOSS_COLOR = 0x2ED3D9;
	private static final double ALERT_RANGE = 32;

	private static int bossId = -1;
	private static Set<Integer> minibossIds = Set.of();
	/** Minibosses already alerted for, so each one only alerts once. */
	private static final Set<Integer> alerted = new HashSet<>();

	private SlayerMobs() {
	}

	/** Called a few times a second. */
	public static void update() {
		Minecraft client = Minecraft.getInstance();
		if (client.level == null || client.player == null || Slayer.quest() == null) {
			bossId = -1;
			minibossIds = Set.of();
			alerted.clear();
			return;
		}
		String owner = "Spawned by: " + client.player.getName().getString();
		int boss = -1;
		Set<Integer> minis = new HashSet<>();
		for (Entity entity : client.level.entitiesForRendering()) {
			if (!(entity instanceof ArmorStand stand) || !stand.hasCustomName()) {
				continue;
			}
			String name = SkyBlockState.clean(stand.getCustomName().getString());
			if (name.contains(owner)) {
				LivingEntity mob = mobUnder(stand);
				if (mob != null) {
					boss = mob.getId();
				}
			} else {
				for (String miniboss : MINIBOSSES) {
					if (name.contains(miniboss)) {
						LivingEntity mob = mobUnder(stand);
						if (mob != null) {
							minis.add(mob.getId());
							if (alerted.add(mob.getId()) && mob.distanceTo(client.player) < ALERT_RANGE) {
								alert(miniboss);
							}
						}
						break;
					}
				}
			}
		}
		bossId = boss;
		minibossIds = minis;
	}

	/** The mob a name tag belongs to: the nearest living, non-armor-stand entity just below it. */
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
			if (horizontal < 4 && dy > -1 && dy < 5 && horizontal + dy * dy < bestDistance) {
				best = living;
				bestDistance = horizontal + dy * dy;
			}
		}
		return best;
	}

	private static void alert(String miniboss) {
		KittyConfig config = KittyConfig.get();
		if (!config.minibossAlerts) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		client.gui.hud.setTimes(3, 25, 8);
		client.gui.hud.setTitle(Component.literal("MINIBOSS").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
		client.gui.hud.setSubtitle(Component.literal(miniboss).withStyle(ChatFormatting.GRAY));
		if (config.sounds) {
			client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING.value(), 1.6F, 0.7F));
		}
	}

	/** Your slayer boss, or {@code null} if it isn't spawned (or not in render distance). */
	public static LivingEntity boss() {
		Minecraft client = Minecraft.getInstance();
		if (bossId < 0 || client.level == null) {
			return null;
		}
		return client.level.getEntity(bossId) instanceof LivingEntity living ? living : null;
	}

	/** Outline color for an entity, or -1 if it shouldn't be outlined. */
	public static int outlineColor(Entity entity) {
		KittyConfig config = KittyConfig.get();
		// Mechanics first: the blaze boss takes its attunement's color
		int mechanic = config.bossHelper ? BossMechanics.outlineColor(entity) : -1;
		if (mechanic != -1) {
			return mechanic;
		}
		int pest = Pests.outlineColor(entity);
		if (pest != -1) {
			return pest;
		}
		int feature = com.exkor.kittyaddon.features.Features.outlineColor(entity);
		if (feature != -1) {
			return feature;
		}
		if (config.bossHighlight && entity.getId() == bossId) {
			return BOSS_COLOR;
		}
		if (config.minibossHighlight && minibossIds.contains(entity.getId())) {
			return MINIBOSS_COLOR;
		}
		return -1;
	}
}
