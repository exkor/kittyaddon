package com.exkor.kittyaddon.compat

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.input.KeyEvent

val KEYBOARD_TYPE: InputConstants.Type = InputConstants.Type.KEYSYM

val KeyEvent.scanCodeCompat get() = scancode

const val CURSOR_RESIZE_NWSE = org.lwjgl.glfw.GLFW.GLFW_RESIZE_NWSE_CURSOR

const val CURSOR_RESIZE_NESW = org.lwjgl.glfw.GLFW.GLFW_RESIZE_NESW_CURSOR

fun isKeyDown(key: Int) = InputConstants.isKeyDown(com.exkor.kittyaddon.KittyClient.mc.window, key)

fun isMouseDown(button: Int) = run {
    org.lwjgl.glfw.GLFW.glfwGetMouseButton(com.exkor.kittyaddon.KittyClient.mc.window.handle(), button) == org.lwjgl.glfw.GLFW.GLFW_PRESS
}
