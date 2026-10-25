package com.exkor.kittyaddon.skyblock;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.exkor.kittyaddon.KittyAddon;
import com.google.common.collect.ImmutableMultimap;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;

import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.component.ResolvableProfile;

/**
 * How rare each drop is, plus item visuals, keyed by item display name. Generated from the NEU repo and
 * the SkyBlock wiki by {@code scripts/gen_drop_chances.py}.
 */
public final class DropChances {
	private static final String RESOURCE = "/assets/kittyaddon/drop_chances.json";
	private static final Map<String, DropInfo> DROPS = load();

	/**
	 * @param chance  best base drop chance in percent, or {@code null} for loot that only comes from chests
	 * @param meter   lowest Catacombs RNG meter score, or {@code null} if it isn't dungeon chest loot
	 * @param crop    whether {@code chance} is per crop broken (Rare Crops) rather than per kill
	 * @param id      SkyBlock item id, for price lookups
	 * @param item    vanilla item to draw it as
	 * @param model   Hypixel's own item model from their server resource pack, or {@code null}
	 * @param texture base64 skin texture for custom player heads, or {@code null}
	 * @param color   dye color for leather armor, or {@code null}
	 * @param chest   best chance per Kuudra paid chest in percent, or {@code null}
	 * @param slayer  drop chance per slayer boss ("Revenant Horror V" to percent), empty if not a slayer drop
	 * @param slayerMeter slayer RNG meter XP needed per slayer ("Revenant Horror" to XP), empty if none
	 */
	public record DropInfo(Double chance, Long meter, boolean crop, String id, String item, String model, String texture,
			Integer color, Double chest, Map<String, Double> slayer, Map<String, Long> slayerMeter) {
	}

	private DropChances() {
	}

	/** Returns what's known about the drop, or {@code null} if the item isn't in any mob drop table. */
	public static DropInfo get(String itemName) {
		return DROPS.get(itemName);
	}

	/** The SkyBlock item id for a drop, or {@code null} if it isn't in the table. */
	public static String id(String itemName) {
		DropInfo info = DROPS.get(itemName);
		return info != null ? info.id() : null;
	}

	/** Builds an item stack that looks like the SkyBlock item, falling back to a nether star. */
	public static ItemStack createStack(String itemName) {
		DropInfo info = DROPS.get(itemName);
		if (info == null) {
			return new ItemStack(Items.NETHER_STAR);
		}

		return createStack(info.item(), info.model(), info.texture(), info.color());
	}

	/**
	 * Builds a stack from generated visuals: a vanilla item id, Hypixel's item model, a player head skin and a
	 * leather dye color (all but the item optional).
	 */
	public static ItemStack createStack(String itemId, String modelId, String texture, Integer color) {
		Identifier id = itemId != null ? Identifier.tryParse(itemId) : null;
		Item item = id == null ? Items.NETHER_STAR : BuiltInRegistries.ITEM.getOptional(id).orElse(Items.NETHER_STAR);
		ItemStack stack = new ItemStack(item);
		// Hypixel's custom model when their resource pack is loaded (on the server), so it looks like in game
		Identifier model = modelId != null ? Identifier.tryParse(modelId) : null;
		if (model != null && hasItemModel(model)) {
			stack.set(DataComponents.ITEM_MODEL, model);
		}
		if (color != null) {
			stack.set(DataComponents.DYED_COLOR, new DyedItemColor(color));
		}
		if (texture != null && item == Items.PLAYER_HEAD) {
			PropertyMap properties = new PropertyMap(ImmutableMultimap.of("textures", new Property("textures", texture)));
			// Stable UUID per texture so the skin cache can reuse it between drops
			UUID uuid = UUID.nameUUIDFromBytes(texture.getBytes(StandardCharsets.UTF_8));
			stack.set(DataComponents.PROFILE, ResolvableProfile.createResolved(new GameProfile(uuid, "", properties)));
		}
		return stack;
	}

	/** Whether a resource pack provides this item model definition (assets/ns/items/path.json). */
	private static boolean hasItemModel(Identifier model) {
		Identifier definition = Identifier.fromNamespaceAndPath(model.getNamespace(), "items/" + model.getPath() + ".json");
		return Minecraft.getInstance().getResourceManager().getResource(definition).isPresent();
	}

	/** All known drops by name. */
	public static Map<String, DropInfo> all() {
		return DROPS;
	}

	private static Map<String, Double> slayer(JsonObject drop) {
		if (!drop.has("slayer")) {
			return Map.of();
		}
		Map<String, Double> sources = new HashMap<>();
		drop.getAsJsonObject("slayer").entrySet().forEach(e -> sources.put(e.getKey(), e.getValue().getAsDouble()));
		return Map.copyOf(sources);
	}

	private static Map<String, Long> slayerMeter(JsonObject drop) {
		if (!drop.has("slayerMeter")) {
			return Map.of();
		}
		Map<String, Long> goals = new HashMap<>();
		drop.getAsJsonObject("slayerMeter").entrySet().forEach(e -> goals.put(e.getKey(), e.getValue().getAsLong()));
		return Map.copyOf(goals);
	}

	private static Map<String, DropInfo> load() {
		Map<String, DropInfo> drops = new HashMap<>();
		try (InputStream in = DropChances.class.getResourceAsStream(RESOURCE)) {
			if (in == null) {
				KittyAddon.LOGGER.warn("Missing {}, drop tiers will use Hypixel's message prefix only", RESOURCE);
				return drops;
			}
			JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
				JsonObject drop = entry.getValue().getAsJsonObject();
				drops.put(entry.getKey(), new DropInfo(
						drop.has("chance") ? drop.get("chance").getAsDouble() : null,
						drop.has("meter") ? drop.get("meter").getAsLong() : null,
						drop.has("crop") && drop.get("crop").getAsBoolean(),
						drop.get("id").getAsString(),
						drop.get("item").getAsString(),
						drop.has("model") ? drop.get("model").getAsString() : null,
						drop.has("texture") ? drop.get("texture").getAsString() : null,
						drop.has("color") ? drop.get("color").getAsInt() : null,
						drop.has("chest") ? drop.get("chest").getAsDouble() : null,
						slayer(drop),
						slayerMeter(drop)));
			}
			KittyAddon.LOGGER.info("Loaded drop chances for {} items", drops.size());
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Failed to load {}", RESOURCE, e);
		}
		return drops;
	}
}
