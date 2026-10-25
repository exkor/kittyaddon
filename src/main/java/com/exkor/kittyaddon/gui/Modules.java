package com.exkor.kittyaddon.gui;

import java.util.List;
import java.util.Locale;

import com.exkor.kittyaddon.animation.DropTier;
import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.config.KittyConfig.Accent;
import com.exkor.kittyaddon.config.KittyConfig.CasePick;
import com.exkor.kittyaddon.config.KittyConfig.Popup;
import com.exkor.kittyaddon.gui.Module.Category;
import com.exkor.kittyaddon.kitty.KittySprite;

/** Every module in the click GUI. */
public final class Modules {

	public static final List<Module> ALL = List.of(
			new Module("DropAnimation", Category.DROPS, "Animations when a rare drop is announced",
					() -> cfg().dropAnimations, v -> cfg().dropAnimations = v, List.of(
							new Setting.Choice<>("MinTier", "Drops below this tier are only logged",
									List.of(DropTier.values()), () -> cfg().minimumTier, v -> cfg().minimumTier = v, Modules::tierName),
							new Setting.Bool("Sounds", "Tier sounds and case opening clicks", () -> cfg().sounds, v -> cfg().sounds = v),
							new Setting.Bool("Shake", "Camera shake for very rare and up", () -> cfg().screenShake, v -> cfg().screenShake = v),
							new Setting.Choice<>("Popup", "Totem-style item popup", List.of(Popup.values()),
									() -> cfg().itemPopup, v -> cfg().itemPopup = v, p -> switch (p) {
										case OFF -> "Off";
										case RNGESUS -> "RNGesus";
										case CRAZY_RARE_AND_UP -> "Crazy+";
									}),
							new Setting.Bool("Odds", "Drop chance or RNG meter score under the item", () -> cfg().showOdds, v -> cfg().showOdds = v),
							new Setting.Bool("Price", "Live bazaar / lowest BIN price under the item", () -> cfg().showPrice, v -> cfg().showPrice = v))),

			new Module("CaseOpening", Category.DUNGEONS, "CS:GO style reel for dungeon chest rewards",
					() -> cfg().caseOpening, v -> cfg().caseOpening = v, List.of(
							new Setting.Bool("HideRewards", "Cover reward chests until the reel lands", () -> cfg().hideChestRewards, v -> cfg().hideChestRewards = v),
							new Setting.Bool("Intro", "Case, key and lid animation before the reel", () -> cfg().caseIntro, v -> cfg().caseIntro = v),
							new Setting.Choice<>("PickBy", "Land on the most valuable item (Price) or the rarest by RNG meter (Rarity)",
									List.of(CasePick.values()), () -> cfg().casePick, v -> cfg().casePick = v,
									p -> p == CasePick.PRICE ? "Price" : "Rarity"),
							new Setting.Number("SpinTime", "How long the reel spins", 2, 10, 0.5,
									() -> cfg().spinSeconds, v -> cfg().spinSeconds = (float) v, v -> String.format(Locale.ROOT, "%.1fs", v)))),

			new Module("ChestProfit", Category.DUNGEONS, "Value, open cost and profit of dungeon and Kuudra reward chests",
					() -> cfg().chestProfit, v -> cfg().chestProfit = v, List.of(
							new Setting.Bool("Croesus", "Profit of every chest in the Croesus menu, best one outlined",
									() -> cfg().croesusProfit, v -> cfg().croesusProfit = v))),

			new Module("CropDrops", Category.FARMING, "Animations for Rare Crops like Harvest Feast drops",
					() -> cfg().cropAnimations, v -> cfg().cropAnimations = v, List.of(
							new Setting.Choice<>("Multiplier", "Crop odds x this before picking a tier (higher = less hype)",
									List.of(10, 30, 100, 300, 1000), () -> cfg().cropMultiplier, v -> cfg().cropMultiplier = v, v -> v + "x"))),

			new Module("BossAlerts", Category.SLAYER, "Title and sound when your boss spawns and dies, with kill times",
					() -> cfg().bossAlerts, v -> cfg().bossAlerts = v, List.of(
							new Setting.Bool("Timer", "Kill timer on screen during the fight", () -> cfg().bossTimer, v -> cfg().bossTimer = v),
							new Setting.Bool("Minibosses", "Title and sound when a slayer miniboss spawns near you",
									() -> cfg().minibossAlerts, v -> cfg().minibossAlerts = v))),
			new Module("Highlight", Category.SLAYER, "Glowing outline on your boss (pink) and slayer minibosses (aqua)",
					() -> cfg().bossHighlight || cfg().minibossHighlight,
					v -> { cfg().bossHighlight = v; cfg().minibossHighlight = v; }, List.of(
							new Setting.Bool("Boss", "Outline your own boss", () -> cfg().bossHighlight, v -> cfg().bossHighlight = v),
							new Setting.Bool("Minibosses", "Outline slayer minibosses", () -> cfg().minibossHighlight, v -> cfg().minibossHighlight = v))),
			new Module("BossHelper", Category.SLAYER, "Voidgloom beacons/heads/hits, Blaze attunement + dagger, Rift twinclaws/steak/ichor",
					() -> cfg().bossHelper, v -> cfg().bossHelper = v, List.of()),
			new Module("RngMeter", Category.SLAYER, "Progress toward your selected slayer RNG meter drop",
					() -> cfg().rngMeterHud, v -> cfg().rngMeterHud = v, List.of(
							new Setting.Bool("CaseOpening", "Case opening when the meter pays out", () -> cfg().rngCase, v -> cfg().rngCase = v))),

			new Module("SeaCreatures", Category.FISHING, "Drop animation for rare sea creatures, with catches since your last",
					() -> cfg().seaCreatureAlerts, v -> cfg().seaCreatureAlerts = v, List.of(
							new Setting.Bool("MythicOnly", "Only Mythic creatures like Lord Jawbus and Thunder",
									() -> cfg().mythicOnly, v -> cfg().mythicOnly = v))),

			new Module("TrophyFish", Category.FISHING, "Animation for Gold and Diamond trophy fish, collection and pity (/kittyaddon trophy)",
					() -> cfg().trophyAlerts, v -> cfg().trophyAlerts = v, List.of()),

			new Module("ChinaHat", Category.RENDER, "A cone hat floating over your head in third person (only you see it)",
					() -> cfg().chinaHat, v -> cfg().chinaHat = v, List.of(
							new Setting.Bool("Wireframe", "Outline only, brim and spokes", () -> cfg().chinaHatWireframe, v -> cfg().chinaHatWireframe = v),
							new Setting.ColorPick("Color", "Hat color (click to open the picker)", () -> cfg().chinaHatColor, v -> cfg().chinaHatColor = v),
							new Setting.Bool("Rainbow", "Rainbow running around the brim (speed: ClickGUI RainbowSpeed)",
									() -> cfg().chinaHatRainbow, v -> cfg().chinaHatRainbow = v),
							new Setting.Number("Opacity", "How see-through it is", 0.1, 1, 0.05,
									() -> cfg().chinaHatOpacity, v -> cfg().chinaHatOpacity = (float) v, v -> Math.round(v * 100) + "%"),
							new Setting.Number("Size", "Brim radius", 0.3, 1.2, 0.05,
									() -> cfg().chinaHatSize, v -> cfg().chinaHatSize = (float) v, v -> String.format(Locale.ROOT, "%.2f", v)),
							new Setting.Number("Height", "Tip height", 0.05, 0.8, 0.05,
									() -> cfg().chinaHatHeight, v -> cfg().chinaHatHeight = (float) v, v -> String.format(Locale.ROOT, "%.2f", v)),
							new Setting.Choice<>("Segments", "Smoothness (fewer = low-poly)", List.of(6, 8, 12, 16, 24, 32, 48, 64),
									() -> cfg().chinaHatSegments, v -> cfg().chinaHatSegments = v, String::valueOf),
							new Setting.Bool("Spin", "Slowly rotate", () -> cfg().chinaHatSpin, v -> cfg().chinaHatSpin = v),
							new Setting.Bool("Others", "Also show it on other players", () -> cfg().chinaHatOthers, v -> cfg().chinaHatOthers = v))),

			new Module("Watermark", Category.HUD, "Client name in the top left", () -> cfg().watermark, v -> cfg().watermark = v, List.of()),
			new Module("ArrayList", Category.HUD, "Enabled modules in the top right", () -> cfg().arrayList, v -> cfg().arrayList = v, List.of()),
			new Module("Kitty", Category.HUD, "Your pixel cat. Click it with chat open to pet it, drag to move it. Wardrobe: /kittyaddon kitty",
					() -> cfg().kitty, v -> cfg().kitty = v, List.of(
							new Setting.Choice<>("Corner", "Corner it sits in (resets a dragged position)", List.of(KittySprite.Corner.values()),
									() -> cfg().kittyCorner, v -> {
										cfg().kittyCorner = v;
										cfg().kittyX = -1;
										cfg().kittyY = -1;
									}, c -> c == KittySprite.Corner.BOTTOM_RIGHT ? "Right" : "Left"),
							new Setting.Choice<>("Size", "Pixel size", List.of(1, 2, 3, 4),
									() -> cfg().kittyScale, v -> cfg().kittyScale = v, v -> v + "x"),
							new Setting.Bool("Name", "Show its name above it", () -> cfg().kittyShowName, v -> cfg().kittyShowName = v),
							new Setting.Bool("CatCase", "Cat-shaped case with cat-eared reel cards", () -> cfg().kittyCase, v -> cfg().kittyCase = v),
							new Setting.Bool("PawDrops", "Paw prints and a yarn title instead of confetti", () -> cfg().kittyDrops, v -> cfg().kittyDrops = v),
							new Setting.Bool("Meows", "Meows, purrs and yowls instead of the drop and case sounds", () -> cfg().kittySounds, v -> cfg().kittySounds = v))),
			new Module("InfoHUD", Category.HUD, "SkyBlock area and last drop", () -> cfg().infoHud, v -> cfg().infoHud = v, List.of()),

			new Module("ClickGUI", Category.CLIENT, "This menu. Open with Right Shift or /kittyaddon",
					() -> true, null, List.of(
							new Setting.Choice<>("Color", "Accent color", List.of(Accent.values()),
									() -> cfg().accent, v -> cfg().accent = v, a -> a.label),
							new Setting.Number("RainbowSpeed", "Seconds per rainbow cycle", 1, 10, 0.5,
									() -> cfg().rainbowSeconds, v -> cfg().rainbowSeconds = (float) v, v -> String.format(Locale.ROOT, "%.1fs", v)),
							new Setting.Bool("KittyTheme", "Pastel panels with cat ears and paw print toggles", () -> cfg().kittyTheme, v -> cfg().kittyTheme = v),
							new Setting.Bool("PawCursor", "Paw print cursor in KittyAddon screens", () -> cfg().pawCursor, v -> cfg().pawCursor = v))),
			new Module("Overdue", Category.DROPS, "Attempts since your last rare drop vs. its odds (/kittyaddon overdue)",
					() -> cfg().overdueHud, v -> cfg().overdueHud = v, List.of()),
			new Module("DropLog", Category.CLIENT, "Keep a history of drops, see /kittyaddon drops",
					() -> cfg().logDrops, v -> cfg().logDrops = v, List.of()));

	private Modules() {
	}

	/** The config instance is replaced on load, so always go through get(). */
	private static KittyConfig cfg() {
		return KittyConfig.get();
	}

	private static String tierName(DropTier tier) {
		return switch (tier) {
			case RARE -> "Rare";
			case VERY_RARE -> "VeryRare";
			case CRAZY_RARE -> "CrazyRare";
			case RNGESUS -> "RNGesus";
		};
	}
}
