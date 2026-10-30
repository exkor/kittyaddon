package com.exkor.kittyaddon.skyblock;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.exkor.kittyaddon.config.KittyConfig;
import com.mojang.authlib.properties.Property;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Helpers for the parts of slayer fights people die to, read from the entities and name tags Hypixel shows:
 * <ul>
 * <li>Voidgloom Seraph: hits left in the shield phase, a warning and outline when it throws a beacon and a
 * countdown once it lands (5s to break it), and Nukekubi heads outlined and counted</li>
 * <li>Inferno Demonlord: the boss's current attunement (Ashen, Auric, Spirit, Crystal), which dagger and
 * attunement to hit it with and whether you're holding the right one; the boss is outlined in that color</li>
 * <li>Riftstalker Bloodfiend: a TWINCLAWS warning with its timer, STEAK! once it's low enough to finish, and Blood
 * Ichor / Killer Spring outlined</li>
 * </ul>
 * Name tag and skull formats are from SkyHanni.
 */
public final class BossMechanics {
	/** Skin texture hashes (from SkyHanni's repo) of the heads these mechanics use. */
	private static final String NUKEKUBI = "eb07594e2df273921a77c101d0bfdfa1115abed5b9b2029eb496ceba9bdbb4b3";
	private static final String BLOOD_ICHOR = "c0340923a6de4825a176813d133503eff186db0896e32b6704928c2a2bf68422";
	private static final String KILLER_SPRING = "77f7a7bc8ac86f23ca7bf98afeb76960227e1832fe209a3026f6ceb8bde74f54";

	private static final Pattern HITS = Pattern.compile("(\\d+) Hits?");
	/** Blaze attunement in the boss's name tag: "ASHEN ♨8". */
	private static final Pattern ATTUNEMENT = Pattern.compile("(AURIC|ASHEN|SPIRIT|CRYSTAL) ♨(\\d+)");
	/** "TWINCLAWS 1.2s". */
	private static final Pattern TWINCLAWS = Pattern.compile("TWINCLAWS ([\\d.,]+)s");
	/** Boss health in its name tag: "12.5M❤", "625❤". */
	private static final Pattern HEALTH = Pattern.compile("([\\d.,]+)([kM]?)❤");
	private static final Pattern ATTUNED = Pattern.compile("Attuned: (\\w+)");

	private static final long BEACON_MS = 5_000;
	private static final double RANGE = 24;
	private static final double STEAK_HEALTH = 0.2;

	/** Inferno Demonlord attunements and the daggers that have them. */
	public enum Attunement {
		// Lighter than Hypixel's dark gray so it reads on the HUD
		ASHEN("Ashen", 0xAAAAAA, "Firedust"),
		AURIC("Auric", 0xFFFF55, "Firedust"),
		SPIRIT("Spirit", 0xFFFFFF, "Twilight"),
		CRYSTAL("Crystal", 0x55FFFF, "Twilight");

		public final String label;
		public final int color;
		/** "Firedust" (Firedust, Kindlebane, Pyrochaos) or "Twilight" (Twilight, Mawdredge, Deathripper). */
		public final String dagger;

		Attunement(String label, int color, String dagger) {
			this.label = label;
			this.color = color;
			this.dagger = dagger;
		}
	}

	private static final List<String> FIREDUST_DAGGERS = List.of("Firedust Dagger", "Kindlebane Dagger", "Pyrochaos Dagger");
	private static final List<String> TWILIGHT_DAGGERS = List.of("Twilight Dagger", "Mawdredge Dagger", "Deathripper Dagger");

	// Voidgloom
	private static Integer hits;
	private static final Map<Integer, Vec3> flyingBeacons = new HashMap<>();
	private static final Map<BlockPos, Long> placedBeacons = new HashMap<>();
	private static Set<Integer> nukekubis = Set.of();
	// Blaze
	private static Attunement attunement;
	private static int attunementHits;
	// Rift
	private static Float twinclawsSeconds;
	private static boolean twinclawsAlerted;
	private static float maxHealth;
	private static boolean steakAlerted;
	private static Set<Integer> ichors = Set.of();
	private static Set<Integer> springs = Set.of();

	private BossMechanics() {
	}

	/** Called every tick. */
	public static void tick() {
		Minecraft client = Minecraft.getInstance();
		LivingEntity boss = SlayerMobs.boss();
		String quest = Slayer.quest();
		if (client.level == null || client.player == null || quest == null || boss == null || !KittyConfig.get().bossHelper) {
			reset();
			return;
		}
		String type = Slayer.typeOf(quest);
		List<String> tags = new ArrayList<>();
		Set<Integer> heads = new HashSet<>();
		Set<Integer> ichor = new HashSet<>();
		Set<Integer> spring = new HashSet<>();
		Set<Integer> beaconsSeen = new HashSet<>();

		for (Entity entity : client.level.entitiesForRendering()) {
			if (!(entity instanceof ArmorStand stand) || stand.distanceTo(boss) > RANGE) {
				continue;
			}
			if (stand.hasCustomName() && isAbove(stand, boss)) {
				tags.add(SkyBlockState.clean(stand.getCustomName().getString()));
			}
			ItemStack helmet = stand.getItemBySlot(EquipmentSlot.HEAD);
			if (helmet.isEmpty()) {
				continue;
			}
			if (helmet.is(Items.BEACON)) {
				beaconsSeen.add(stand.getId());
				if (flyingBeacons.put(stand.getId(), stand.position()) == null && type.equals("Voidgloom Seraph")) {
					alert("BEACON!", ChatFormatting.DARK_RED, "Break it before it lands", SoundEvents.NOTE_BLOCK_BASS.value());
				}
			} else if (helmet.is(Items.PLAYER_HEAD)) {
				String skin = skin(helmet);
				if (skin.contains(NUKEKUBI)) {
					heads.add(stand.getId());
				} else if (skin.contains(BLOOD_ICHOR)) {
					ichor.add(stand.getId());
				} else if (skin.contains(KILLER_SPRING)) {
					spring.add(stand.getId());
				}
			}
		}

		// A beacon that stopped flying has landed: find the block it became
		flyingBeacons.entrySet().removeIf(entry -> {
			if (beaconsSeen.contains(entry.getKey())) {
				return false;
			}
			BlockPos around = BlockPos.containing(entry.getValue());
			for (BlockPos pos : BlockPos.betweenClosed(around.offset(-2, -3, -2), around.offset(2, 2, 2))) {
				if (client.level.getBlockState(pos).is(Blocks.BEACON)) {
					placedBeacons.put(pos.immutable(), Util.getMillis());
					break;
				}
			}
			return true;
		});
		placedBeacons.keySet().removeIf(pos -> !client.level.getBlockState(pos).is(Blocks.BEACON)
				|| Util.getMillis() - placedBeacons.get(pos) > BEACON_MS + 2_000);

		nukekubis = heads;
		ichors = ichor;
		springs = spring;
		readTags(tags, boss, type);
	}

	private static void readTags(List<String> tags, LivingEntity boss, String type) {
		hits = null;
		attunement = null;
		twinclawsSeconds = null;
		Float health = null;
		for (String tag : tags) {
			Matcher m;
			if ((m = HITS.matcher(tag)).find() && type.equals("Voidgloom Seraph")) {
				hits = Integer.parseInt(m.group(1));
			}
			if ((m = ATTUNEMENT.matcher(tag)).find()) {
				attunement = Attunement.valueOf(m.group(1));
				attunementHits = Integer.parseInt(m.group(2));
			}
			if ((m = TWINCLAWS.matcher(tag)).find()) {
				twinclawsSeconds = Float.parseFloat(m.group(1).replace(",", "."));
			}
			if (health == null && (m = HEALTH.matcher(tag)).find() && tag.contains("Bloodfiend")) {
				health = parseHealth(m.group(1), m.group(2));
			}
		}

		if (twinclawsSeconds != null && !twinclawsAlerted) {
			twinclawsAlerted = true;
			alert("TWINCLAWS", ChatFormatting.GOLD, "Get ready to block", SoundEvents.ANVIL_LAND);
		} else if (twinclawsSeconds == null) {
			twinclawsAlerted = false;
		}

		if (health != null) {
			maxHealth = Math.max(maxHealth, health);
			if (!steakAlerted && health <= maxHealth * STEAK_HEALTH) {
				steakAlerted = true;
				alert("STEAK!", ChatFormatting.RED, "Finish it with your Steak Stake", SoundEvents.PLAYER_LEVELUP);
			}
		}
	}

	private static float parseHealth(String number, String suffix) {
		float value = Float.parseFloat(number.replace(",", ""));
		return switch (suffix) {
			case "k" -> value * 1_000;
			case "M" -> value * 1_000_000;
			default -> value;
		};
	}

	/** Whether a name tag stand floats over the boss (its health / hits / attunement lines). */
	private static boolean isAbove(ArmorStand stand, LivingEntity boss) {
		double dx = stand.getX() - boss.getX();
		double dz = stand.getZ() - boss.getZ();
		double dy = stand.getY() - boss.getY();
		return dx * dx + dz * dz < 4 && dy > -1 && dy < 5;
	}

	/** The decoded skin JSON of a player head (it contains the texture URL), or "". */
	private static String skin(ItemStack head) {
		ResolvableProfile profile = head.get(DataComponents.PROFILE);
		if (profile == null) {
			return "";
		}
		for (Property property : profile.partialProfile().properties().get("textures")) {
			try {
				return new String(Base64.getDecoder().decode(property.value()), StandardCharsets.UTF_8);
			} catch (IllegalArgumentException e) {
				return "";
			}
		}
		return "";
	}

	private static void alert(String title, ChatFormatting color, String subtitle, SoundEvent sound) {
		Minecraft client = Minecraft.getInstance();
		client.gui.hud.setTimes(0, 25, 5);
		client.gui.hud.setTitle(Component.literal(title).withStyle(color, ChatFormatting.BOLD));
		client.gui.hud.setSubtitle(Component.literal(subtitle).withStyle(ChatFormatting.GRAY));
		if (KittyConfig.get().sounds) {
			client.getSoundManager().play(SimpleSoundInstance.forUI(sound, 1.0F, 0.9F));
		}
	}

	private static void reset() {
		hits = null;
		flyingBeacons.clear();
		placedBeacons.clear();
		nukekubis = Set.of();
		attunement = null;
		twinclawsSeconds = null;
		twinclawsAlerted = false;
		maxHealth = 0;
		steakAlerted = false;
		ichors = Set.of();
		springs = Set.of();
	}

	/** Outline color for mechanic entities (beacons, heads, ichor) and the attuned blaze boss, or -1. */
	public static int outlineColor(Entity entity) {
		int id = entity.getId();
		if (flyingBeacons.containsKey(id)) {
			return 0xFF2020;
		}
		if (nukekubis.contains(id)) {
			return 0xFFAA00;
		}
		if (ichors.contains(id)) {
			return 0xAA0000;
		}
		if (springs.contains(id)) {
			return 0xFF55FF;
		}
		LivingEntity boss = SlayerMobs.boss();
		if (attunement != null && boss != null && boss.getId() == id) {
			return attunement.color;
		}
		return -1;
	}

	/** Lines for the boss helper HUD under the crosshair: text and color. */
	public record Line(String text, int color) {
	}

	/** Most urgent first: the first line is drawn bigger. */
	public static List<Line> lines() {
		List<Line> lines = new ArrayList<>();
		for (long placed : placedBeacons.values()) {
			double left = Math.max(0, (BEACON_MS - (Util.getMillis() - placed)) / 1000.0);
			lines.add(new Line(String.format(Locale.ROOT, "BEACON %.1fs", left), 0xFFFF3030));
		}
		if (!flyingBeacons.isEmpty()) {
			lines.add(new Line("BEACON THROWN", 0xFFFF3030));
		}
		if (twinclawsSeconds != null) {
			lines.add(new Line(String.format(Locale.ROOT, "TWINCLAWS %.1fs", twinclawsSeconds), 0xFFFFAA00));
		}
		if (steakAlerted) {
			lines.add(new Line("STEAK IT", 0xFFFF5555));
		}
		if (attunement != null) {
			lines.add(new Line(attunement.label.toUpperCase(Locale.ROOT) + " ♨" + attunementHits, 0xFF000000 | attunement.color));
			lines.add(daggerAdvice(attunement));
		}
		if (hits != null) {
			lines.add(new Line(hits + " Hits", 0xFFFF55FF));
		}
		if (!nukekubis.isEmpty()) {
			lines.add(new Line("Nukekubi heads: " + nukekubis.size(), 0xFFFFAA00));
		}
		if (!ichors.isEmpty()) {
			lines.add(new Line("Blood Ichor: " + ichors.size(), 0xFFAA0000));
		}
		return lines;
	}

	/** Whether the dagger in your hand is the right one with the right attunement. */
	private static Line daggerAdvice(Attunement needed) {
		ItemStack held = Minecraft.getInstance().player.getMainHandItem();
		String name = SkyBlockState.clean(held.getHoverName().getString());
		List<String> right = needed.dagger.equals("Firedust") ? FIREDUST_DAGGERS : TWILIGHT_DAGGERS;
		List<String> wrong = needed.dagger.equals("Firedust") ? TWILIGHT_DAGGERS : FIREDUST_DAGGERS;
		if (wrong.stream().anyMatch(name::contains)) {
			return new Line("Swap to your " + needed.dagger + " dagger", 0xFFFF5555);
		}
		if (right.stream().noneMatch(name::contains)) {
			return new Line("Hit with " + needed.dagger + " dagger (" + needed.label + ")", 0xFFAAAAAA);
		}
		String attuned = attunedTo(held);
		if (attuned != null && !attuned.equalsIgnoreCase(needed.label)) {
			return new Line("Right-click to attune " + needed.label, 0xFFFFFF55);
		}
		return new Line("✔ Right dagger", 0xFF55FF55);
	}

	private static String attunedTo(ItemStack dagger) {
		ItemLore lore = dagger.get(DataComponents.LORE);
		if (lore == null) {
			return null;
		}
		for (Component line : lore.lines()) {
			Matcher m = ATTUNED.matcher(SkyBlockState.clean(line.getString()));
			if (m.find()) {
				return m.group(1);
			}
		}
		return null;
	}
}
