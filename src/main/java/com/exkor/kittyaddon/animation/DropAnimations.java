package com.exkor.kittyaddon.animation;

import java.util.ArrayDeque;
import java.util.Deque;

import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.kitty.Kitty;
import com.exkor.kittyaddon.render.Cosmetics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.world.item.ItemStack;

/** Plays drop animations one at a time; extra drops wait in a short queue. */
public final class DropAnimations {
	private static final int MAX_QUEUED = 3;

	private static final Deque<DropAnimation> queue = new ArrayDeque<>();
	private static DropAnimation current;

	private DropAnimations() {
	}

	/** @param priceId SkyBlock item id to show the current price for, or {@code null} */
	public static void play(DropTier tier, String itemName, int itemColor, String subtitle, String priceId) {
		enqueue(new DropAnimation(tier, itemName, itemColor, subtitle, priceId));
	}

	/** The same animation with its own title and icon, e.g. "MYTHIC SEA CREATURE!" with the creature's head. */
	public static void play(DropTier tier, String title, ItemStack icon, String name, int color, String subtitle) {
		enqueue(new DropAnimation(tier, title, icon, name, color, subtitle, null));
	}

	private static void enqueue(DropAnimation animation) {
		KittyConfig config = KittyConfig.get();
		if (!config.dropAnimations || animation.tier().ordinal() < config.minimumTier.ordinal()) {
			return;
		}
		if (queue.size() >= MAX_QUEUED) {
			queue.pollFirst();
		}
		queue.addLast(animation);
	}

	/** Whether an animation is playing or waiting to play. */
	public static boolean isPlaying() {
		return current != null && !current.isFinished() || !queue.isEmpty();
	}

	/** Removes the animation for an item, playing or queued (its RNG meter case opening replaces it). */
	public static void cancel(String itemName) {
		queue.removeIf(animation -> animation.itemName().equals(itemName));
		if (current != null && current.itemName().equals(itemName)) {
			current = null;
		}
	}

	/** Stops the current animation and drops any queued ones. */
	public static void skip() {
		current = null;
		queue.clear();
	}

	static void render(GuiGraphicsExtractor graphics) {
		if (current == null || current.isFinished()) {
			current = queue.pollFirst();
			if (current == null) {
				return;
			}
			current = current.restarted();
			Kitty.react(current.tier(), current.icon(), current.itemName(), current.subtitle());
			Cosmetics.pulse(current.tier());
			Minecraft client = Minecraft.getInstance();
			KittyConfig config = KittyConfig.get();
			if (config.sounds) {
				for (SoundInstance sound : current.tier().sounds()) {
					client.getSoundManager().play(sound);
				}
			}
			if (config.shouldPopup(current.tier())) {
				if (client.player != null) {
					client.player.displayItemActivation(current.icon());
				}
			}
		}
		current.render(graphics);
	}
}
