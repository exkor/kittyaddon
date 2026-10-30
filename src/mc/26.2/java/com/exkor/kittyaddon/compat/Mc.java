package com.exkor.kittyaddon.compat;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionfc;
import org.lwjgl.glfw.GLFW;

/** The few calls that differ between Minecraft versions, Minecraft 26.2 edition (there's a 26.3 twin in src/mc/26.3). */
public final class Mc {
	public static final InputConstants.Type KEYBOARD = InputConstants.Type.KEYSYM;

	private Mc() {
	}

	public static void rotate(PoseStack poseStack, Quaternionfc rotation) {
		poseStack.mulPose(rotation);
	}

	/** The totem-style item pop-up. */
	public static void displayItemActivation(Minecraft client, ItemStack stack) {
		client.gameRenderer.displayItemActivation(stack);
	}

	public static void setCursorHidden(Minecraft client, boolean hidden) {
		GLFW.glfwSetInputMode(client.getWindow().handle(), GLFW.GLFW_CURSOR, hidden ? GLFW.GLFW_CURSOR_HIDDEN : GLFW.GLFW_CURSOR_NORMAL);
	}

	/** OpenGL id of the main render target's color texture (what the GUI draws into), or 0 off the OpenGL backend. */
	public static int mainTargetGlId() {
		var texture = Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTexture();
		return texture instanceof com.mojang.blaze3d.opengl.GlTexture gl ? gl.glId() : 0;
	}

	/** A particle packet's speed. */
	public static float particleSpeed(net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket packet) {
		return packet.getMaxSpeed();
	}

	public static boolean isSwinging(net.minecraft.world.entity.LivingEntity entity) {
		return entity.swinging;
	}
}
