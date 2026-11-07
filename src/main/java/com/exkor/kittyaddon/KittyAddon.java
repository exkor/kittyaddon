package com.exkor.kittyaddon;

import com.exkor.kittyaddon.compat.Mc;

import com.exkor.kittyaddon.animation.ChestReveal;
import com.exkor.kittyaddon.animation.Overlay;
import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.gui.ClientHud;
import com.exkor.kittyaddon.gui.DropInventoryScreen;
import com.exkor.kittyaddon.hud.BossHelperHud;
import com.exkor.kittyaddon.hud.FarmingHud;
import com.exkor.kittyaddon.hud.InfoHud;
import com.exkor.kittyaddon.kitty.Kitty;
import com.exkor.kittyaddon.kitty.PawCursor;
import com.exkor.kittyaddon.render.ChinaHat;
import com.exkor.kittyaddon.render.Cosmetics;
import com.exkor.kittyaddon.hud.OverdueHud;
import com.exkor.kittyaddon.hud.SlayerHud;
import com.mojang.blaze3d.platform.InputConstants;
import com.exkor.kittyaddon.skyblock.BossMechanics;
import com.exkor.kittyaddon.skyblock.FarmingTracker;
import com.exkor.kittyaddon.skyblock.JacobContests;
import com.exkor.kittyaddon.skyblock.Pests;
import com.exkor.kittyaddon.skyblock.OverdueTracker;
import com.exkor.kittyaddon.skyblock.Prices;
import com.exkor.kittyaddon.skyblock.RareDropTracker;
import com.exkor.kittyaddon.skyblock.SkyBlockState;
import com.exkor.kittyaddon.skyblock.Slayer;
import com.exkor.kittyaddon.skyblock.TrophyFish;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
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

	private static final KeyMapping.Category KEY_CATEGORY = KeyMapping.Category.register(id("main"));
	private static final KeyMapping CLICK_GUI = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.kittyaddon.click_gui", Mc.KEYBOARD, InputConstants.KEY_RSHIFT, KEY_CATEGORY));

	private static final KeyMapping DROP_INVENTORY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.kittyaddon.drop_inventory", Mc.KEYBOARD, InputConstants.UNKNOWN.getValue(), KEY_CATEGORY));

	@Override
	public void onInitializeClient() {
		KittyConfig.load();
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (pendingScreen != null) {
				client.gui.setScreen(pendingScreen);
				pendingScreen = null;
			}
			while (DROP_INVENTORY.consumeClick()) {
				if (client.gui.screen() == null) {
					client.gui.setScreen(new DropInventoryScreen());
				}
			}
			while (CLICK_GUI.consumeClick()) {
				if (client.gui.screen() == null) {
					client.gui.setScreen(new com.exkor.kittyaddon.menu.KittyMenuScreen());
				}
			}
			// Sidebar four times a second: often enough for boss spawn/kill times, cheap enough to not matter
			if (++ticks % 5 == 0) {
				SkyBlockState.update(client);
				Slayer.update();
				Pests.update();
				JacobContests.update();
			}
			if (ticks % 20 == 0) {
				// Keep prices warm so they're ready the moment something drops
				if (SkyBlockState.isOnSkyBlock()) {
					Prices.refreshIfStale();
				}
			}
			BossMechanics.tick();
			Kitty.tick();
			FarmingTracker.tick();
			Cosmetics.tick();
			ChestReveal.tick();
			OverdueTracker.tick();
		});

		ClientReceiveMessageEvents.GAME.register(RareDropTracker::onGameMessage);
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> KittyAddonCommand.register(dispatcher));
		HudElementRegistry.addLast(id("client_hud"), ClientHud::render);
		HudElementRegistry.addLast(id("info_hud"), InfoHud::render);
		HudElementRegistry.addLast(id("slayer_hud"), SlayerHud::render);
		HudElementRegistry.addLast(id("overdue_hud"), OverdueHud::render);
		HudElementRegistry.addLast(id("boss_helper"), BossHelperHud::render);
		HudElementRegistry.addLast(id("farming_hud"), FarmingHud::render);
		HudElementRegistry.addLast(id("kitty"), Kitty::render);
		HudElementRegistry.addLast(id("drop_animation"), Overlay::renderHud);
		Overlay.register();
		ChestReveal.register();
		OverdueTracker.register();
		Slayer.register();
		TrophyFish.register();
		Kitty.register();
		FarmingTracker.register();
		PawCursor.register();
		ChinaHat.register();
		Cosmetics.register();
		com.exkor.kittyaddon.features.Features.init();
		com.exkor.kittyaddon.KittyClient.init();
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> Kitty.flush());
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> Kitty.flush());

		LOGGER.info("KittyAddon loaded");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
