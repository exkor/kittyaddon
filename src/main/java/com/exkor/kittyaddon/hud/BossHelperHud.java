package com.exkor.kittyaddon.hud;

import java.util.List;

import com.exkor.kittyaddon.skyblock.BossMechanics;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix3x2fStack;

/** Slayer mechanic callouts (attunement, beacon countdown, hits, twinclaws) just under the crosshair. */
public final class BossHelperHud {
	private BossHelperHud() {
	}

	public static void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		if (client.gui.hud.isHidden() || client.player == null) {
			return;
		}
		List<BossMechanics.Line> lines = BossMechanics.lines();
		if (lines.isEmpty()) {
			return;
		}
		Font font = client.font;
		int cx = graphics.guiWidth() / 2;
		float y = graphics.guiHeight() / 2F + 14;
		Matrix3x2fStack pose = graphics.pose();
		for (int i = 0; i < lines.size(); i++) {
			BossMechanics.Line line = lines.get(i);
			// The first line (the most urgent) is bigger
			float scale = i == 0 ? 1.5F : 1F;
			pose.pushMatrix();
			pose.translate(cx, y);
			pose.scale(scale, scale);
			graphics.centeredText(font, line.text(), 0, 0, line.color());
			pose.popMatrix();
			y += font.lineHeight * scale + 2;
		}
	}
}
