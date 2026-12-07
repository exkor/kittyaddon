package com.exkor.kittyaddon.compat

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.input.KeyEvent

val KEYBOARD_TYPE: InputConstants.Type = InputConstants.Type.KEYBOARD

val KeyEvent.scanCodeCompat get() = keycode

const val CURSOR_RESIZE_NWSE = org.lwjgl.sdl.SDLMouse.SDL_SYSTEM_CURSOR_NWSE_RESIZE

const val CURSOR_RESIZE_NESW = org.lwjgl.sdl.SDLMouse.SDL_SYSTEM_CURSOR_NESW_RESIZE

fun isKeyDown(key: Int) = InputConstants.isKeyDown(key)

fun isMouseDown(button: Int) = run {
    org.lwjgl.sdl.SDLMouse.SDL_GetMouseState(null, null) and (1 shl (button - 1)) != 0
}
