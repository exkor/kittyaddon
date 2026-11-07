package com.exkor.kittyaddon.gui;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.exkor.kittyaddon.KittyAddon;
import com.exkor.kittyaddon.config.KittyConfig;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Util;

/** Watermark in the top left and the ArrayList of enabled modules in the top right. */
public final class ClientHud {
	static final String VERSION = FabricLoader.getInstance().getModContainer(KittyAddon.MOD_ID)
			.map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("");
	/** Slide-in progress per module, 0 hidden to 1 shown. */
	private static final Map<String, Float> slide = new HashMap<>();
	private static long lastFrameMs = Util.getMillis();

	private ClientHud() {
	}

	/** Height taken by the watermark, so other top-left HUD elements can sit below it. */
	public static int watermarkHeight() {
		return KittyConfig.get().watermark ? 12 : 0;
	}

	public static void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		if (client.gui.hud.isHidden() || client.getDebugOverlay().showDebugScreen()) {
			return;
		}
		long now = Util.getMillis();
		float dt = Math.min((now - lastFrameMs) / 1000F, 0.1F);
		lastFrameMs = now;

		Font font = client.font;
		KittyConfig config = KittyConfig.get();
		if (config.watermark) {
			int x = 2;
			graphics.text(font, "Kitty", x, 2, 0xFF000000 | Theme.accent(0), true);
			x += font.width("Kitty");
			graphics.text(font, "Addon", x, 2, Theme.TEXT, true);
			x += font.width("Addon");
			graphics.text(font, " " + VERSION, x, 2, Theme.TEXT_DIM, true);
		}
		if (config.arrayList) {
			renderArrayList(graphics, font, dt);
		}
	}

	private static void renderArrayList(GuiGraphicsExtractor graphics, Font font, float dt) {
		List<Module> shown = Modules.ALL.stream()
				.filter(Module::isToggleable)
				.sorted(Comparator.comparingInt((Module m) -> font.width(m.label())).reversed())
				.toList();

		int screenWidth = graphics.guiWidth();
		// Rows past the bottom edge are dropped rather than drawn off screen
		int bottom = graphics.guiHeight() - 11;
		float y = 2;
		for (Module module : shown) {
			float target = module.isEnabled() ? 1F : 0F;
			float progress = slide.getOrDefault(module.name(), target);
			progress += Math.signum(target - progress) * Math.min(Math.abs(target - progress), dt * 6F);
			slide.put(module.name(), progress);
			if (progress <= 0.01F || y > bottom) {
				continue;
			}

			String label = module.label();
			int textWidth = font.width(label);
			float eased = 1F - (1F - progress) * (1F - progress);
			int right = screenWidth - 2 + (int) ((1F - eased) * (textWidth + 6));
			int left = right - textWidth - 4;
			int top = (int) y;
			int accent = Theme.accent(top / 2);

			graphics.fill(left, top, right, top + 11, 0x90000000);
			graphics.fill(right, top, right + 1, top + 11, 0xFF000000 | accent);
			graphics.text(font, label, left + 2, top + 2, 0xFF000000 | accent, true);
			y += 11 * eased;
		}
	}
}
