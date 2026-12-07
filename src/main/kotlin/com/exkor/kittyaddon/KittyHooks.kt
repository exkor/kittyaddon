package com.exkor.kittyaddon

import com.exkor.kittyaddon.event.EventBus
import com.exkor.kittyaddon.event.impl.ChatMessageEvent
import com.exkor.kittyaddon.event.impl.ScreenEvent
import com.exkor.kittyaddon.init.types.ISelfInit
import com.exkor.kittyaddon.kitty.Kitty
import com.exkor.kittyaddon.mixin.AbstractContainerScreenAccessor
import com.exkor.kittyaddon.mixin.hooks.IAbstractContainerScreen
import com.exkor.kittyaddon.utils.ChatUtils.unformattedText
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen

/** Game events the cat reacts to that come from chat, and the cat sitting on top of open menus. */
object KittyHooks: ISelfInit {
    private val INQUISITOR = Regex("""You dug out an? Minos Inquisitor!""")
    // Not checked against a real contest yet: "You earned a GOLD medal ..." from the game (or Jacob), about a contest
    private val MEDAL = Regex("""^(?:\[NPC] Jacob: )?(?:You )?(?:earned|got|received) an? (BRONZE|SILVER|GOLD|PLATINUM|DIAMOND) medal\b""", RegexOption.IGNORE_CASE)

    override fun init() {
        EventBus.register<ChatMessageEvent> {
            val text = event.component.unformattedText.trim()
            when {
                INQUISITOR.containsMatchIn(text) -> Kitty.onInquisitor()
                text == "KUUDRA DOWN!" -> Kitty.onKuudraKilled()
                "contest" in text.lowercase() -> MEDAL.find(text)?.let { Kitty.onContestMedal(it.groupValues[1].uppercase()) }
            }
        }

        EventBus.register<ScreenEvent.PostRender> {
            val screen = event.screen as? AbstractContainerScreen<*> ?: return@register
            // Creative's tabs sit along the top edge
            if (screen is CreativeModeInventoryScreen) return@register
            val left = (screen as IAbstractContainerScreen).leftPos
            val top = (screen as IAbstractContainerScreen).topPos
            val width = (screen as AbstractContainerScreenAccessor).`kittyaddon$imageWidth`()
            // On the top edge, near the right corner
            Kitty.drawOnMenu(event.context, (left + width - 22).toFloat(), top.toFloat() + 1, event.mouseX)
        }
    }
}
