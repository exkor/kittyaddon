package com.exkor.kittyaddon.gui;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** A toggleable feature in the click GUI, backed by KittyConfig fields. */
public record Module(String name, Category category, String description, BooleanSupplier enabled,
		Consumer<Boolean> setEnabled, List<Setting> settings) {

	public enum Category {
		DROPS("Drops"),
		DUNGEONS("Dungeons"),
		FARMING("Farming"),
		SLAYER("Slayer"),
		FISHING("Fishing"),
		RENDER("Render"),
		WORLD("World"),
		HUD("HUD"),
		CLIENT("Client");

		public final String title;

		Category(String title) {
			this.title = title;
		}
	}

	public boolean isEnabled() {
		return enabled.getAsBoolean();
	}

	public void toggle() {
		setEnabled.accept(!isEnabled());
	}

	/** The name as shown on screen: "FarmingHUD" reads "Farming HUD". */
	public String label() {
		return spaced(name);
	}

	/** Spaces a CamelCase name, keeping acronyms (GUI, HUD) and a few names that are one word together. */
	public static String spaced(String name) {
		if (name.equals("ArrayList")) return name;
		return name.replaceAll("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])", " ").replaceAll("\\bRng\\b", "RNG");
	}

	/** Modules like ClickGUI are always on and only hold settings. */
	public boolean isToggleable() {
		return setEnabled != null;
	}
}
