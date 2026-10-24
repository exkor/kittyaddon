package com.exkor.kittyaddon;

import com.exkor.kittyaddon.animation.ChestReveal;
import com.exkor.kittyaddon.animation.Overlay;
import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.hud.InfoHud;
import com.exkor.kittyaddon.skyblock.Prices;
import com.exkor.kittyaddon.skyblock.RareDropTracker;
import com.exkor.kittyaddon.skyblock.SkyBlockState;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class KittyAddon implements ClientModInitializer {
	public static final String MOD_ID = "kittyaddon";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private int ticks;
	/** Screen to open next tick; commands run while the chat screen is still closing. */
	private static Screen pendingScreen;

	public static void openNextTick(Screen screen) {
		pendingScreen = screen;
	}

	@Override
	public void onInitializeClient() {
		KittyConfig.load();
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (pendingScreen != null) {
				client.setScreen(pendingScreen);
				pendingScreen = null;
			}
			// The sidebar only changes about once a second, no need to rescan every tick
			if (++ticks % 20 == 0) {
				SkyBlockState.update(client);
				// Keep prices warm so they're ready the moment something drops
				if (SkyBlockState.isOnSkyBlock()) {
					Prices.refreshIfStale();
				}
			}
			ChestReveal.tick();
		});

		ClientReceiveMessageEvents.GAME.register(RareDropTracker::onGameMessage);
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> KittyAddonCommand.register(dispatcher));
		HudElementRegistry.addLast(id("info_hud"), InfoHud::render);
		HudElementRegistry.addLast(id("drop_animation"), Overlay::renderHud);
		Overlay.register();
		ChestReveal.register();

		LOGGER.info("KittyAddon loaded");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
