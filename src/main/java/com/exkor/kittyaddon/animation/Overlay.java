package com.exkor.kittyaddon.animation;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import com.exkor.kittyaddon.gui.ChestProfit;
import com.exkor.kittyaddon.gui.VisitorHelper;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

/**
 * Draws case openings and drop animations. Normally they're part of the HUD, but the HUD sits under open
 * screens, and chest rewards arrive while the chest GUI is open, so with a screen open they draw on top of it.
 */
public final class Overlay {
	private Overlay() {
	}

	/** Screens we've hooked; init runs again on resize, which would otherwise register a second listener. */
	private static final Set<Screen> hooked = Collections.newSetFromMap(new WeakHashMap<>());

	public static void register() {
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (!hooked.add(screen)) {
				return;
			}
			ScreenEvents.afterExtract(screen).register((s, graphics, mouseX, mouseY, delta) -> {
				ChestProfit.render(s, graphics);
				VisitorHelper.render(s, graphics);
				// Above the screen's items and tooltips
				graphics.nextStratum();
				ChestReveal.renderCover(s, graphics);
				render(graphics);
			});
		});
	}

	public static void renderHud(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		if (Minecraft.getInstance().gui.screen() == null) {
			render(graphics);
		}
	}

	private static void render(GuiGraphicsExtractor graphics) {
		CaseOpening.render(graphics);
		DropAnimations.render(graphics);
	}
}
