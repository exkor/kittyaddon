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

	/** Modules like ClickGUI are always on and only hold settings. */
	public boolean isToggleable() {
		return setEnabled != null;
	}
}
