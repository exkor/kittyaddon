package com.exkor.kittyaddon.skyblock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Garden basics shared by the farming features: which crop is which, prices, and reading the tab list. */
public final class Garden {
	/**
	 * @param tools    SkyBlock id prefixes of the crop's farming tools
	 * @param blocks   vanilla block ids that drop it
	 * @param npc      NPC sell price per crop
	 * @param enchanted bazaar id of the enchanted form and how many crops go into one
	 * @param elite    the crop's key in EliteBot's contest brackets
	 */
	public enum Crop {
		WHEAT("Wheat", List.of("THEORETICAL_HOE_WHEAT"), List.of("wheat"), 6, "ENCHANTED_WHEAT", 160, "wheat"),
		CARROT("Carrot", List.of("THEORETICAL_HOE_CARROT"), List.of("carrots"), 3, "ENCHANTED_CARROT", 160, "carrot"),
		POTATO("Potato", List.of("THEORETICAL_HOE_POTATO"), List.of("potatoes"), 3, "ENCHANTED_POTATO", 160, "potato"),
		NETHER_WART("Nether Wart", List.of("THEORETICAL_HOE_WARTS"), List.of("nether_wart"), 4, "ENCHANTED_NETHER_STALK", 160, "wart"),
		PUMPKIN("Pumpkin", List.of("PUMPKIN_DICER"), List.of("pumpkin"), 10, "ENCHANTED_PUMPKIN", 160, "pumpkin"),
		MELON("Melon", List.of("MELON_DICER"), List.of("melon"), 2, "ENCHANTED_MELON", 160, "melon"),
		COCOA_BEANS("Cocoa Beans", List.of("COCO_CHOPPER"), List.of("cocoa"), 3, "ENCHANTED_COCOA", 160, "cocoa"),
		SUGAR_CANE("Sugar Cane", List.of("THEORETICAL_HOE_CANE"), List.of("sugar_cane"), 4, "ENCHANTED_SUGAR", 160, "cane"),
		CACTUS("Cactus", List.of("CACTUS_KNIFE"), List.of("cactus"), 4, "ENCHANTED_CACTUS_GREEN", 160, "cactus"),
		MUSHROOM("Mushroom", List.of("FUNGI_CUTTER"), List.of("red_mushroom", "brown_mushroom"), 10, "ENCHANTED_RED_MUSHROOM", 160, "mushroom"),
		SUNFLOWER("Sunflower", List.of("THEORETICAL_HOE_SUNFLOWER"), List.of("sunflower"), 4, "ENCHANTED_SUNFLOWER", 160, "sunflower"),
		WILD_ROSE("Wild Rose", List.of("THEORETICAL_HOE_WILD_ROSE"), List.of("rose_bush", "wild_rose"), 4, "ENCHANTED_WILD_ROSE", 160, "wildrose"),
		MOONFLOWER("Moonflower", List.of("THEORETICAL_HOE_MOONFLOWER"), List.of("moonflower"), 4, "ENCHANTED_MOONFLOWER", 160, "moonflower");

		public final String label;
		final List<String> tools;
		final List<String> blocks;
		final double npc;
		final String enchanted;
		final int perEnchanted;
		public final String elite;

		Crop(String label, List<String> tools, List<String> blocks, double npc, String enchanted, int perEnchanted, String elite) {
			this.label = label;
			this.tools = tools;
			this.blocks = blocks;
			this.npc = npc;
			this.enchanted = enchanted;
			this.perEnchanted = perEnchanted;
			this.elite = elite;
		}

		/** Coins per crop: the NPC price, or selling the enchanted form on the bazaar if that pays more. */
		public double price() {
			Double bazaar = Prices.get(enchanted);
			return bazaar != null ? Math.max(npc, bazaar / perEnchanted) : npc;
		}

		/** "Sugar Cane", "Cocoa Beans", "Mushroom" (also matches "Red Mushroom", "Melon Slice"). */
		public static Crop byName(String name) {
			String clean = name.strip().toLowerCase(Locale.ROOT);
			for (Crop crop : values()) {
				String label = crop.label.toLowerCase(Locale.ROOT);
				if (clean.equals(label) || clean.contains(label)) {
					return crop;
				}
			}
			return null;
		}

		public static Crop byBlock(String blockId) {
			for (Crop crop : values()) {
				if (crop.blocks.contains(blockId)) {
					return crop;
				}
			}
			return null;
		}

		/** The crop a farming tool is for, from its SkyBlock id ("THEORETICAL_HOE_WHEAT_3"). */
		public static Crop byTool(String id) {
			if (id == null) {
				return null;
			}
			for (Crop crop : values()) {
				if (crop.tools.stream().anyMatch(id::startsWith)) {
					return crop;
				}
			}
			return null;
		}
	}

	private Garden() {
	}

	public static boolean inGarden() {
		String area = SkyBlockState.getArea();
		return SkyBlockState.isOnSkyBlock() && (area.contains("Garden") || area.contains("Plot"));
	}

	/** Crops farmed with a tool, from its Cultivating counter (or the older counter), or -1. */
	public static long toolCounter(ItemStack stack) {
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		if (data == null) {
			return -1;
		}
		CompoundTag tag = data.copyTag();
		long cultivating = tag.getLongOr("farmed_cultivating", -1);
		return cultivating >= 0 ? cultivating : tag.getLongOr("mined_crops", -1);
	}

	/** The tab list's lines, cleaned of formatting. */
	public static List<String> tabLines() {
		List<String> lines = new ArrayList<>();
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		if (connection == null) {
			return lines;
		}
		for (PlayerInfo info : connection.getListedOnlinePlayers()) {
			if (info.getTabListDisplayName() != null) {
				lines.add(SkyBlockState.clean(info.getTabListDisplayName().getString()));
			}
		}
		return lines;
	}
}
