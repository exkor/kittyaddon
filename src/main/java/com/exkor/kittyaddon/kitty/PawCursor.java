package com.exkor.kittyaddon.kitty;

import com.exkor.kittyaddon.compat.Mc;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.gui.ClickGui;
import com.exkor.kittyaddon.fishgui.KittyMenuScreen;
import com.exkor.kittyaddon.gui.DropInventoryScreen;
import com.exkor.kittyaddon.gui.KillStatsScreen;
import com.exkor.kittyaddon.gui.SlayerCollectionScreen;
import com.exkor.kittyaddon.gui.TrophyFishScreen;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

/** A paw print instead of the mouse cursor in KittyAddon's own screens. */
public final class PawCursor {
	/** Toe beans (t) and the big pad (p), with a dark outline (o). Hotspot is the top-left toe. */
	private static final String[] PAW = {
			".oo..oo..",
			"otto.otto",
			"otto.otto",
			".oo...oo.",
			"o.oooo..o",
			".opppppo.",
			"opppppppo",
			"opppppppo",
			".ooooooo.",
	};
	private static final Set<Screen> hooked = Collections.newSetFromMap(new WeakHashMap<>());

	private PawCursor() {
	}

	public static void register() {
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (!isKittyScreen(screen)) {
				return;
			}
			setHidden(KittyConfig.get().pawCursor);
			if (!hooked.add(screen)) {
				return;
			}
			ScreenEvents.afterExtract(screen).register((s, graphics, mouseX, mouseY, delta) -> {
				if (KittyConfig.get().pawCursor) {
					graphics.nextStratum();
					draw(graphics, mouseX, mouseY);
				}
				// Follow the setting being toggled while the screen is open
				setHidden(KittyConfig.get().pawCursor);
			});
			ScreenEvents.remove(screen).register(s -> setHidden(false));
		});
	}

	private static boolean isKittyScreen(Screen screen) {
		return screen instanceof ClickGui || screen instanceof KittyMenuScreen || screen instanceof KittyScreen || screen instanceof DropInventoryScreen
				|| screen instanceof SlayerCollectionScreen || screen instanceof KillStatsScreen || screen instanceof TrophyFishScreen;
	}

	private static boolean hidden;

	private static void setHidden(boolean hide) {
		if (hide == hidden) {
			return;
		}
		hidden = hide;
		Mc.setCursorHidden(Minecraft.getInstance(), hide);
	}

	private static void draw(GuiGraphicsExtractor graphics, int x, int y) {
		int pink = 0xFF000000 | KittyConfig.get().accent.rgb;
		if (KittyConfig.get().accent == KittyConfig.Accent.RAINBOW) {
			pink = 0xFFFF7FBF;
		}
		for (int r = 0; r < PAW.length; r++) {
			for (int c = 0; c < PAW[r].length(); c++) {
				int color = switch (PAW[r].charAt(c)) {
					case 'o' -> 0xFF2A1A24;
					case 't' -> 0xFFFFB3D9;
					case 'p' -> pink;
					default -> 0;
				};
				if (color != 0) {
					graphics.fill(x + c, y + r, x + c + 1, y + r + 1, color);
				}
			}
		}
	}
}
