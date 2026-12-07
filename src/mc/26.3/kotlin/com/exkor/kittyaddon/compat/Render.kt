package com.exkor.kittyaddon.compat

import com.mojang.blaze3d.platform.TextInputManager
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.model.Model
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.renderer.OrderedSubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.world.InteractionHand
import org.joml.Quaternionfc

val refreshRate get() = 144

fun PoseStack.rotateCompat(quaternion: Quaternionfc) = rotate(quaternion)

fun TextInputManager.onFocusChange(owner: Any, focused: Boolean) = onTextInputFocusChange(owner, focused)

fun <S: Any> OrderedSubmitNodeCollector.submitModelCompat(
    model: Model<in S>,
    state: S,
    poseStack: PoseStack,
    renderType: RenderType,
    light: Int, overlay: Int,
    tintColor: Int, outlineColor: Int
) =
    submitModel(model, state, poseStack, renderType, light, overlay, tintColor, null, outlineColor)

fun LocalPlayer.swingMainHand() {
    swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false)
}