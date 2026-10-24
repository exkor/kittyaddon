package com.exkor.kittyaddon.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import com.exkor.kittyaddon.animation.DropTier;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Settings screen: each button cycles through its option's values. Saved on close. */
public class ConfigScreen extends Screen {
	private static final int BUTTON_WIDTH = 200;
	private static final int ROW = 22;

	private final Screen parent;
	private final List<Section> sections = new ArrayList<>();
	private int y;

	private record Section(String name, int x, int y) {
	}

	public ConfigScreen(Screen parent) {
		super(Component.literal("KittyAddon Settings"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		KittyConfig c = KittyConfig.get();
		int left = width / 2 - BUTTON_WIDTH - 5;
		int right = width / 2 + 5;

		sections.clear();
		y = 40;
		section(left, "Drops");
		toggle(left, "Drop animations", () -> c.dropAnimations, v -> c.dropAnimations = v, "Animations when a rare drop is announced");
		cycle(right, "Minimum tier", List.of(DropTier.values()), () -> c.minimumTier, v -> c.minimumTier = v, ConfigScreen::tierName,
				"Drops below this tier are only logged, not animated");
		y += ROW;
		toggle(left, "Sounds", () -> c.sounds, v -> c.sounds = v, "Tier sounds and the case opening clicks");
		cycle(right, "Item popup", List.of(KittyConfig.Popup.values()), () -> c.itemPopup, v -> c.itemPopup = v,
				p -> switch (p) {
					case OFF -> "Off";
					case RNGESUS -> "RNGesus";
					case CRAZY_RARE_AND_UP -> "Crazy rare+";
				}, "Pops the item up in your face like a totem of undying");
		y += ROW;
		toggle(left, "Show odds", () -> c.showOdds, v -> c.showOdds = v, "Drop chance or RNG meter score under the item");
		toggle(right, "Show price", () -> c.showPrice, v -> c.showPrice = v, "Live bazaar / lowest BIN price under the item");
		y += ROW;
		cycle(left, "Crop multiplier", List.of(10, 30, 100, 300, 1000), () -> c.cropMultiplier, v -> c.cropMultiplier = v, v -> v + "x",
				"Rare Crop odds are multiplied by this before picking a tier. Higher = crops count as less rare.");

		y += ROW + 14;
		section(left, "Dungeon chests");
		toggle(left, "Case opening", () -> c.caseOpening, v -> c.caseOpening = v, "CS:GO style reel for dungeon chest rewards");
		toggle(right, "Hide chest rewards", () -> c.hideChestRewards, v -> c.hideChestRewards = v,
				"Cover reward chests until the reel lands, and hold back the RARE REWARD! chat line");
		y += ROW;
		cycle(left, "Spin time", List.of(3F, 4F, 5.5F, 7F, 9F), () -> c.spinSeconds, v -> c.spinSeconds = v,
				v -> String.format(Locale.ROOT, "%.1fs", v), "How long the reel spins before landing");

		y += ROW + 14;
		section(left, "Other");
		toggle(left, "Info HUD", () -> c.infoHud, v -> c.infoHud = v, "Area and last drop in the top left");
		toggle(right, "Log drops", () -> c.logDrops, v -> c.logDrops = v, "Keep a history of drops, see /kittyaddon drops");

		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
				.bounds(width / 2 - 100, height - 30, 200, 20).build());
	}

	private void section(int x, String name) {
		sections.add(new Section(name, x, y - 11));
	}

	private void toggle(int x, String name, Supplier<Boolean> getter, Consumer<Boolean> setter, String tooltip) {
		cycle(x, name, List.of(true, false), getter, setter, v -> v ? "On" : "Off", tooltip);
	}

	private <T> void cycle(int x, String name, List<T> values, Supplier<T> getter, Consumer<T> setter,
			Function<T, String> label, String tooltip) {
		Function<T, Component> message = v -> Component.literal(name + ": ")
				.append(Component.literal(label.apply(v)).withStyle(v instanceof Boolean b && !b ? ChatFormatting.RED : ChatFormatting.GREEN));
		addRenderableWidget(Button.builder(message.apply(getter.get()), button -> {
			int index = values.indexOf(getter.get());
			T next = values.get((index + 1) % values.size());
			setter.accept(next);
			button.setMessage(message.apply(next));
		}).bounds(x, y, BUTTON_WIDTH, 20).tooltip(Tooltip.create(Component.literal(tooltip))).build());
	}

	private static String tierName(DropTier tier) {
		return switch (tier) {
			case RARE -> "Rare";
			case VERY_RARE -> "Very rare";
			case CRAZY_RARE -> "Crazy rare";
			case RNGESUS -> "RNGesus";
		};
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		graphics.centeredText(font, title, width / 2, 12, 0xFFFFFFFF);
		for (Section section : sections) {
			graphics.text(font, section.name(), section.x(), section.y(), 0xFFAAAAAA);
		}
	}

	@Override
	public void onClose() {
		KittyConfig.save();
		minecraft.setScreen(parent);
	}
}
