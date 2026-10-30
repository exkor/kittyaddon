package com.exkor.kittyaddon.compat;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionfc;
import org.lwjgl.sdl.SDLMouse;

/** The few calls that differ between Minecraft versions, Minecraft 26.3 edition (there's a 26.2 twin in src/mc/26.2). */
public final class Mc {
	public static final InputConstants.Type KEYBOARD = InputConstants.Type.KEYBOARD;

	private Mc() {
	}

	public static void rotate(PoseStack poseStack, Quaternionfc rotation) {
		poseStack.rotate(rotation);
	}

	/** The totem-style item pop-up. */
	public static void displayItemActivation(Minecraft client, ItemStack stack) {
		if (client.player != null) {
			client.player.displayItemActivation(stack);
		}
	}

	/** 26.3 runs on SDL instead of GLFW. */
	public static void setCursorHidden(Minecraft client, boolean hidden) {
		if (hidden) {
			SDLMouse.SDL_HideCursor();
		} else {
			SDLMouse.SDL_ShowCursor();
		}
	}

	/** OpenGL id of the main render target's color texture (what the GUI draws into), or 0 off the OpenGL backend. */
	public static int mainTargetGlId() {
		var texture = Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTexture();
		return texture instanceof com.mojang.renderpearl.backend.opengl.GlTexture gl ? gl.glId() : 0;
	}

	/** A particle packet's speed. */
	public static float particleSpeed(net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket packet) {
		return packet.xMaxSpeed();
	}

	public static boolean isSwinging(net.minecraft.world.entity.LivingEntity entity) {
		return ((com.exkor.kittyaddon.mixin.version.LivingEntitySwingAccessor) entity).kittyaddon$swingState().isSwinging();
	}
}
