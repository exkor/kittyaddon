package com.exkor.kittyaddon.config;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

import com.exkor.kittyaddon.KittyAddon;
import com.exkor.kittyaddon.animation.DropTier;
import com.exkor.kittyaddon.kitty.KittySprite;
import com.exkor.kittyaddon.render.Cosmetics;
import com.exkor.kittyaddon.render.Environment;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.loader.api.FabricLoader;

/** Settings, saved to config/kittyaddon.json. Edited in game with the click GUI (Right Shift or /kittyaddon). */
public final class KittyConfig {
	public static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("kittyaddon.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static KittyConfig instance = new KittyConfig();

	/** Which tiers pop the item up in your face like a totem. */
	public enum Popup { OFF, RNGESUS, CRAZY_RARE_AND_UP }

	/** How a reward chest's case opening picks the item to land on. */
	public enum CasePick { PRICE, RARITY }

	/** The old accent presets; only read from older config files and turned into accentColor / accentRainbow. */
	public enum Accent {
		RED("Red", 0xE0303A),
		PINK("Pink", 0xFF5FA8),
		PURPLE("Purple", 0x9B59F5),
		BLUE("Blue", 0x3F8CFF),
		CYAN("Cyan", 0x2ED3D9),
		GREEN("Green", 0x3BD16F),
		ORANGE("Orange", 0xFF8A2A),
		RAINBOW("Rainbow", 0);

		public final String label;
		public final int rgb;

		Accent(String label, int rgb) {
			this.label = label;
			this.rgb = rgb;
		}
	}

	// Drop animations
	public boolean dropAnimations = false;
	public DropTier minimumTier = DropTier.RARE;
	public boolean sounds = true;
	public boolean screenShake = true;
	public Popup itemPopup = Popup.RNGESUS;
	public boolean showOdds = true;
	public boolean showPrice = true;
	public boolean cropAnimations = false;
	/** Rare Crop chances are multiplied by this before tiering, since crops break far faster than mobs die. */
	public int cropMultiplier = 100;

	// Dungeon chests
	public boolean caseOpening = false;
	public boolean hideChestRewards = true;
	public CasePick casePick = CasePick.PRICE;
	/** Case, key and lid animation before the reel. */
	public boolean caseIntro = true;
	public float spinSeconds = 5.5F;
	/** Value, cost and profit panel next to reward chests. */
	public boolean chestProfit = false;
	/** Same for every chest in the Croesus run menu, with the best one outlined. */
	public boolean croesusProfit = true;

	// HUD
	public boolean watermark = false;
	public boolean arrayList = false;
	public boolean infoHud = false;

	// Kitty
	public boolean kitty = false;
	public KittySprite.Coat kittyCoat = KittySprite.Coat.BLACK;
	public KittySprite.Accessory kittyAccessory = KittySprite.Accessory.NONE;
	public KittySprite.Corner kittyCorner = KittySprite.Corner.BOTTOM_RIGHT;
	/** It also sits on top of chests and other menus you open. */
	public boolean kittyOnMenus = true;
	public int kittyScale = 2;
	/** Dragged position (left edge and feet) as fractions of the screen, or -1 to sit in the corner. */
	public float kittyX = -1;
	public float kittyY = -1;
	public boolean kittyShowName = true;
	/** Paw print cursor in the mod's screens. */
	public boolean pawCursor = true;
	/** Pastel cat-eared look for the click GUI. */
	/** Meows and purrs instead of the drop and case opening sounds. */
	public boolean kittySounds = false;
	/** Cat-shaped case with cat-eared reel cards. */
	public boolean kittyCase = false;
	/** Paw prints and a yarn title instead of confetti for drop animations. */
	public boolean kittyDrops = false;

	// Client
	/** HUD accent (watermark, ArrayList, chest profit and visitor panels, paw cursor). */
	public int accentColor = 0xE0303A;
	public boolean accentRainbow = false;
	public Accent accent = null;
	public float rainbowSeconds = 4F;
	// Menu look (the menu's UI Customization card)
	public String fmColumnOrder = "";
	public String fmFoldedColumns = "";
	public boolean fmAnimations = true;
	public String fmBgPreset = "Dark Glass";
	public int fmBgCustomColor = 0xFF14181D;
	public int fmBgAlpha = 100;
	public int fmDropDurationMs = 450;
	public int fmStaggerDelayMs = 60;
	public String fmExitStyle = "Floor Fall";
	public int fmButtonColor = 0xFFFF5FA8;
	public int fmButtonAlpha = 100;
	public int fmRowColor = 0xFFFF5FA8;
	public int fmRowAlpha = 15;
	public int fmRowBgAlpha = 100;
	public int guiScaleMain = 100;
	/** The menu's selected sidebar category (a Module.Category name, or empty for all). */
	public String menuCategory = "";
	public boolean logDrops = false;
	public boolean overdueHud = false;

	// Slayer
	public boolean bossAlerts = false;
	public boolean bossTimer = true;
	public boolean rngMeterHud = false;
	/** Case opening when the slayer RNG meter pays out. */
	public boolean rngCase = true;
	public boolean bossHighlight = false;
	public boolean minibossHighlight = false;
	public boolean minibossAlerts = true;
	/** Voidgloom, Inferno Demonlord and Riftstalker mechanic helpers. */
	public boolean bossHelper = false;

	// China hat
	public boolean chinaHat = false;
	public int chinaHatColor = 0xFF4FA3;
	public boolean chinaHatRainbow = false;
	public boolean chinaHatWireframe = false;
	public float chinaHatOpacity = 0.45F;
	/** Brim radius and tip height, in blocks. */
	public float chinaHatSize = 0.6F;
	public float chinaHatHeight = 0.3F;
	public int chinaHatSegments = 32;
	public boolean chinaHatSpin = true;
	/** Also on other players. */
	public boolean chinaHatOthers = false;

	// Garden
	public boolean farmingHud = false;
	public boolean pestHelper = false;
	public boolean pestHighlight = true;
	public boolean pestArrow = true;
	public boolean visitorHelper = false;
	/** Most coins per copper a visitor can cost and still be called "worth it". */
	public float visitorCoinsPerCopper = 5_000;
	public boolean contestTracker = false;
	public boolean contestAlert = true;

	// Character cosmetics (shared with other KittyAddon players by Cosmetics Sync)
	public boolean halo = false;
	public int haloColor = 0xFFE07A;
	public boolean haloRainbow = false;
	public float haloSize = 0.32F;
	public boolean catEars = false;
	public boolean catEarsMatchKitty = true;
	public int catEarsColor = 0x26232B;
	public boolean wings = false;
	public Cosmetics.WingStyle wingStyle = Cosmetics.WingStyle.FEATHER;
	public int wingsColor = 0xFFFFFF;
	public boolean wingsRainbow = false;
	public float wingSize = 1F;
	public boolean trail = false;
	public Cosmetics.TrailType trailType = Cosmetics.TrailType.HEARTS;
	public int trailColor = 0xFF4FA3;
	public boolean trailRainbow = false;
	public boolean trailSprintOnly = false;
	public boolean aura = false;
	public int auraColor = 0xFF4FA3;
	public boolean auraRainbow = false;
	public float auraSize = 0.7F;
	// The old cape; moved into Cosmetics Sync's cape (and turned off here) on the first launch after the change
	public boolean cape = false;
	public Cosmetics.CapeStyle capeStyle = Cosmetics.CapeStyle.GRADIENT;
	public int capeColor = 0xFF4FA3;
	public int capeColor2 = 0x1E1B21;

	// Environment (client-side)
	public boolean environment = false;
	public boolean skyTint = true;
	public int skyColor = 0xFFB3D9;
	public boolean skyRainbow = false;
	public boolean fogTint = true;
	public int fogColor = 0xFFC8E4;
	public float tintStrength = 0.5F;
	public boolean fullbright = false;
	public boolean weatherOverride = false;
	public Environment.Weather weather = Environment.Weather.CLEAR;
	public boolean timeChanger = false;
	/** Minecraft time of day: 0 sunrise, 6000 noon, 12000 sunset, 18000 midnight. */
	public int timeOfDay = 12500;

	// Fishing
	/** Drop animation when you catch a rare sea creature. */
	public boolean seaCreatureAlerts = false;
	public boolean mythicOnly = false;
	/** Drop animation for Gold and Diamond trophy fish. */
	public boolean trophyAlerts = false;

	public static KittyConfig get() {
		return instance;
	}

	public static void load() {
		if (!Files.exists(FILE)) {
			save();
			return;
		}
		try (Reader reader = Files.newBufferedReader(FILE)) {
			KittyConfig loaded = GSON.fromJson(reader, KittyConfig.class);
			if (loaded != null) {
				instance = loaded;
			}
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Couldn't read {}, using defaults", FILE, e);
		}
		// Fields missing from an older file come back null
		if (instance.minimumTier == null) {
			instance.minimumTier = DropTier.RARE;
		}
		if (instance.itemPopup == null) {
			instance.itemPopup = Popup.RNGESUS;
		}
		if (instance.casePick == null) {
			instance.casePick = CasePick.PRICE;
		}
		if (instance.accent != null) {
			if (instance.accent == Accent.RAINBOW) instance.accentRainbow = true;
			else instance.accentColor = instance.accent.rgb;
			instance.accent = null;
		}
		if (instance.kittyCoat == null) {
			instance.kittyCoat = KittySprite.Coat.BLACK;
		}
		if (instance.kittyAccessory == null) {
			instance.kittyAccessory = KittySprite.Accessory.NONE;
		}
		if (instance.kittyCorner == null) {
			instance.kittyCorner = KittySprite.Corner.BOTTOM_RIGHT;
		}
		if (instance.wingStyle == null) {
			instance.wingStyle = Cosmetics.WingStyle.FEATHER;
		}
		if (instance.trailType == null) {
			instance.trailType = Cosmetics.TrailType.HEARTS;
		}
		if (instance.capeStyle == null) {
			instance.capeStyle = Cosmetics.CapeStyle.GRADIENT;
		}
		if (instance.weather == null) {
			instance.weather = Environment.Weather.CLEAR;
		}
		if (instance.fmColumnOrder == null) {
			instance.fmColumnOrder = "";
		}
		if (instance.fmFoldedColumns == null) {
			instance.fmFoldedColumns = "";
		}
		// The old background presets became the color they stood for; the menu only has a color picker now
		if (instance.fmBgPreset != null && !instance.fmBgPreset.equals("Custom")) {
			instance.fmBgCustomColor = switch (instance.fmBgPreset) {
				case "Deep Blue" -> 0xFF0F1E3D;
				case "Crimson" -> 0xFF3D0F14;
				case "Violet" -> 0xFF2A0F3D;
				default -> 0xFF14181D;
			};
		}
		instance.fmBgPreset = "Custom";
		if (instance.fmExitStyle == null) {
			instance.fmExitStyle = "Floor Fall";
		}
		if (instance.menuCategory == null) {
			instance.menuCategory = "";
		}
	}

	public static void save() {
		com.exkor.kittyaddon.features.FmConfig.save();
		try (Writer writer = Files.newBufferedWriter(FILE)) {
			GSON.toJson(instance, writer);
		} catch (Exception e) {
			KittyAddon.LOGGER.error("Couldn't save {}", FILE, e);
		}
	}

	public boolean shouldPopup(DropTier tier) {
		return switch (itemPopup) {
			case OFF -> false;
			case RNGESUS -> tier == DropTier.RNGESUS;
			case CRAZY_RARE_AND_UP -> tier.ordinal() >= DropTier.CRAZY_RARE.ordinal();
		};
	}
}
