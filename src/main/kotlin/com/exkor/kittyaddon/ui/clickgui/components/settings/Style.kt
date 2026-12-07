package com.exkor.kittyaddon.ui.clickgui.components.settings

import com.exkor.kittyaddon.menu.ScreenTheme
import com.exkor.kittyaddon.utils.ColorUtils.withAlpha
import com.exkor.kittyaddon.utils.NumbersUtils.div
import com.exkor.kittyaddon.utils.NumbersUtils.minus
import com.exkor.kittyaddon.utils.NumbersUtils.plus
import com.exkor.kittyaddon.utils.SoundUtils
import com.exkor.kittyaddon.utils.render.Render2D.drawRect
import com.exkor.kittyaddon.utils.render.Render2D.drawString
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.sounds.SoundEvents
import java.awt.Color

/** Colors for the HUD editor, notifications and feature screens; all follow the menu's UI Customization. */
object Style {
    val accentColor get() = Color(ScreenTheme.accent() or 0xFF000000.toInt(), true)
    val accentColorTrans get() = accentColor.withAlpha(120)
    /** A card or window body. */
    val panelColor get() = Color(ScreenTheme.cardBg(), true)
    /** A row, button or field on a panel. */
    val rowColor get() = Color(ScreenTheme.rowButton() or 0xFF000000.toInt(), true)
    /** Recessed areas: input fields, open dropdowns. */
    val insetColor get() = Color(ScreenTheme.SUBROW_BG, true)
    /** Outlines, slider tracks and switches that are off. */
    val borderColor get() = Color(ScreenTheme.TRACK, true)
    val textColor get() = Color(ScreenTheme.TEXT_COLOR, true)
    val subtextColor get() = Color(ScreenTheme.SUBTEXT_COLOR, true)
    val settingBackgroundColor get() = rowColor.withAlpha(140)
    val sliderBackgroundColor get() = borderColor

    fun drawBackground(ctx: GuiGraphicsExtractor, x: Number, y: Number, w: Number, h: Number) {
        ctx.drawRect(x, y, w, h, settingBackgroundColor)
    }

    fun drawHoverBar(ctx: GuiGraphicsExtractor, x: Number, y: Number, height: Number, anim: Float) {
        if (anim <= 0.01f) return
        val barH = (height - 6f) * anim
        val barY = y + (height / 2f) - (barH / 2f)
        ctx.drawRect(x, barY, 1.5f, barH, accentColor.withAlpha((200 * anim).toInt()))
    }

    fun drawNudgedText(ctx: GuiGraphicsExtractor, text: String, x: Float, y: Float, anim: Float, color: Color = Color.WHITE) {
        val xOffset = 2f * anim
        ctx.drawString(text, x + xOffset, y, color)
    }

    fun drawSlider(ctx: GuiGraphicsExtractor, x: Float, y: Float, w: Float, progress: Float, color: Color) {
        val kSize = 4f
        val h = 2.5f
        ctx.drawRect(x, y, w, h, sliderBackgroundColor)
        ctx.drawRect(x, y, w * progress, h, color)
        ctx.drawRect(x + (w * progress) - (kSize / 2f), y + (h / 2f) - (kSize / 2f), kSize, kSize)
    }

    fun playClickSound(pitch: Float) = SoundUtils.playSound(SoundEvents.UI_BUTTON_CLICK, 0.25f, pitch)
}