package com.exkor.kittyaddon.hud;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.gui.ClientHud;
import com.exkor.kittyaddon.skyblock.RareDropTracker;
import com.exkor.kittyaddon.skyblock.SkyBlockState;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

public final class InfoHud {
	private InfoHud() {
	}

	public static void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		if (!KittyConfig.get().infoHud || !SkyBlockState.isOnSkyBlock() || client.gui.hud.isHidden()) {
			return;
		}

		int x = 4;
		int y = 4 + ClientHud.watermarkHeight();
		String area = SkyBlockState.getArea().isEmpty() ? "Unknown" : SkyBlockState.getArea();
		graphics.text(client.font, "Area: " + area, x, y, 0xFF55FFFF, true);

		String drop = RareDropTracker.getLastDrop();
		if (drop != null) {
			graphics.text(client.font, "Last drop: " + drop, x, y + 10, 0xFFFFAA00, true);
		}
	}
}
