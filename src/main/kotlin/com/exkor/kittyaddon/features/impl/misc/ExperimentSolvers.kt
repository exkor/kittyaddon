package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.config.types.ColorSetting
import com.exkor.kittyaddon.config.types.ToggleSetting
import com.exkor.kittyaddon.event.impl.ContainerEvent
import com.exkor.kittyaddon.event.impl.TickEvent
import com.exkor.kittyaddon.features.Feature
import com.exkor.kittyaddon.utils.ChatUtils.removeFormatting
import com.exkor.kittyaddon.utils.ColorUtils.withAlpha
import com.exkor.kittyaddon.utils.items.ItemUtils.lore
import com.exkor.kittyaddon.utils.render.Render2D.drawCenteredString
import com.exkor.kittyaddon.utils.render.Render2D.highlight
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.awt.Color

/** Solvers for the Experimentation Table's Chronomatron, Ultrasequencer and Superpairs. */
object ExperimentSolvers: Feature("Shows what to click in the Experimentation Table add-ons.") {
    private val chronomatron by ToggleSetting("Chronomatron", true).withDescription("Remembers the color sequence and highlights the next color to click.")
    private val ultrasequencer by ToggleSetting("Ultrasequencer", true).withDescription("Remembers the numbers and shows them on the hidden slots.")
    private val superpairs by ToggleSetting("Superpairs", true).withDescription("Shows every item you've uncovered on its slot, and highlights matching pairs.")
    private val nextColor by ColorSetting("Next Click", Color(80, 220, 120).withAlpha(170))
    private val afterColor by ColorSetting("Click After", Color(240, 200, 60).withAlpha(110))
    private val pairColor by ColorSetting("Known Pair", Color(80, 200, 255).withAlpha(150))

    private enum class Game { CHRONOMATRON, ULTRASEQUENCER, SUPERPAIRS }

    // Slot 4 shows the round (or Superpairs' clicks left), slot 49 the phase
    private const val ROUND_SLOT = 4
    private const val PHASE_SLOT = 49
    private val ROUND = Regex("""Round: (\d+)""")
    private val TIMER = Regex("""^Timer: \d+s$""")
    private val HIDDEN_CARD = Regex("""^(?:\?|Click any button!|Click a second button!|Next button is instantly rewarded!)$""")

    private var game: Game? = null
    private var showing = false

    // Chronomatron: colors in the order they lit up, and which were lit last tick
    private val sequence = mutableListOf<String>()
    private val litLastTick = mutableSetOf<Int>()
    private var clicked = 0
    private var round = 0

    // Ultrasequencer: the number on each slot while they're shown
    private val numbers = mutableMapOf<Int, Int>()

    // Superpairs: what each uncovered slot hides
    private val revealed = mutableMapOf<Int, ItemStack>()
    private var lastClicked = - 1

    override fun init() {
        register<ContainerEvent.Open> { reset(gameFor(event.screen.title.string)) }
        register<ContainerEvent.Close> { reset(null) }

        register<TickEvent.End> {
            val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return@register reset(null)
            val current = gameFor(screen.title.string) ?: return@register reset(null)
            if (current != game) reset(current)
            val slots = chestSlots(screen)
            when (current) {
                Game.CHRONOMATRON -> if (chronomatron.value) tickChronomatron(slots)
                Game.ULTRASEQUENCER -> if (ultrasequencer.value) tickUltrasequencer(slots)
                Game.SUPERPAIRS -> if (superpairs.value) tickSuperpairs(slots)
            }
        }

        register<ContainerEvent.SlotClick> {
            if (showing) return@register
            val slot = event.screen.menu.slots.getOrNull(event.slotId) ?: return@register
            when (game) {
                Game.CHRONOMATRON -> if (sequence.getOrNull(clicked) == colorOf(slot.item)) clicked ++
                Game.ULTRASEQUENCER -> if (numbers[slot.index] == clicked + 1) clicked ++
                Game.SUPERPAIRS -> lastClicked = slot.index
                else -> Unit
            }
        }

        register<ContainerEvent.Render.Slot.Post> {
            val slot = event.slot
            if (slot.container is Inventory) return@register
            when (game) {
                Game.CHRONOMATRON -> if (chronomatron.value && ! showing) {
                    val color = colorOf(slot.item) ?: return@register
                    when (color) {
                        sequence.getOrNull(clicked) -> slot.highlight(event.context, nextColor.value, 5)
                        sequence.getOrNull(clicked + 1) -> slot.highlight(event.context, afterColor.value, 4)
                    }
                }

                Game.ULTRASEQUENCER -> if (ultrasequencer.value && ! showing) {
                    val number = numbers[slot.index] ?: return@register
                    if (number <= clicked) return@register
                    when (number) {
                        clicked + 1 -> slot.highlight(event.context, nextColor.value, 5)
                        clicked + 2 -> slot.highlight(event.context, afterColor.value, 4)
                    }
                    event.context.drawCenteredString("$number", slot.x + 8.5, slot.y + 4.5)
                }

                Game.SUPERPAIRS -> if (superpairs.value && isHidden(slot.item)) {
                    val item = revealed[slot.index] ?: return@register
                    val key = pairKey(item)
                    if (! isPowerup(item) && revealed.any { (i, other) -> i != slot.index && isHidden(slotItem(i)) && pairKey(other) == key }) {
                        slot.highlight(event.context, pairColor.value, 5)
                    }
                    event.context.pose().pushMatrix()
                    event.context.pose().translate(slot.x + 2f, slot.y + 2f)
                    event.context.pose().scale(0.75f, 0.75f)
                    event.context.item(item, 0, 0)
                    event.context.pose().popMatrix()
                }

                null -> Unit
            }
        }
    }

    private fun gameFor(title: String) = when {
        title.startsWith("Chronomatron (") -> Game.CHRONOMATRON
        title.startsWith("Ultrasequencer (") -> Game.ULTRASEQUENCER
        title.startsWith("Superpairs (") -> Game.SUPERPAIRS
        else -> null
    }

    private fun reset(next: Game?) {
        game = next
        showing = false
        sequence.clear()
        litLastTick.clear()
        numbers.clear()
        revealed.clear()
        clicked = 0
        round = 0
        lastClicked = - 1
    }

    private fun slotItem(index: Int): ItemStack =
        (mc.gui.screen() as? AbstractContainerScreen<*>)?.menu?.slots?.getOrNull(index)?.item ?: ItemStack.EMPTY

    private fun chestSlots(screen: AbstractContainerScreen<*>): List<Slot> = screen.menu.slots.filter { it.container !is Inventory }

    /** Slot 49 reads "Remember the pattern!" while the game shows you the pattern and "Timer: 5s" on your turn. */
    private fun updatePhase(slots: List<Slot>): Boolean? {
        val status = slots.getOrNull(PHASE_SLOT)?.item?.hoverName?.string?.removeFormatting()?.trim() ?: return null
        return when {
            status == "Remember the pattern!" -> true
            TIMER.matches(status) -> false
            else -> null
        }
    }

    private fun readRound(slots: List<Slot>) =
        slots.getOrNull(ROUND_SLOT)?.item?.let { stack -> (listOf(stack.hoverName.string) + stack.lore).firstNotNullOfOrNull { ROUND.find(it.removeFormatting()) } }
            ?.groupValues?.get(1)?.toIntOrNull()

    private fun tickChronomatron(slots: List<Slot>) {
        val phase = updatePhase(slots) ?: return
        readRound(slots)?.let { round = it }
        if (phase && ! showing) {
            // A new round replays the whole pattern plus one
            sequence.clear()
            litLastTick.clear()
            clicked = 0
        }
        showing = phase
        // The last color of the pattern can still be lit just after the timer starts, so keep reading until
        // the pattern is as long as the round (and you haven't clicked yet)
        if (! showing && (clicked > 0 || round in 1 .. sequence.size)) return

        // A color lights up as terracotta; note each one as it turns on
        val litNow = slots.filter { it.index < 45 && isLit(it.item) }.map { it.index }.toSet()
        val newColors = litNow.filter { it !in litLastTick }.mapNotNull { colorOf(slots[it].item) }.distinct()
        sequence.addAll(newColors)
        litLastTick.clear()
        litLastTick.addAll(litNow)
    }

    private fun tickUltrasequencer(slots: List<Slot>) {
        val phase = updatePhase(slots) ?: return
        if (phase && ! showing) {
            numbers.clear()
            clicked = 0
        }
        showing = phase
        if (! showing) return
        // While shown, each slot in the pattern is named after its number
        for (slot in slots) {
            if (slot.index >= 45) continue
            val number = slot.item.hoverName.string.removeFormatting().trim().toIntOrNull() ?: continue
            numbers[slot.index] = number
        }
    }

    private fun tickSuperpairs(slots: List<Slot>) {
        // The grid is rows 2-5; slot 4 counts your clicks
        for (slot in slots) {
            if (slot.index !in 9 .. 44) continue
            val stack = slot.item
            if (stack.isEmpty || isHidden(stack) || isPane(stack)) continue
            revealed[slot.index] = stack.copy()
        }
    }

    private fun isLit(stack: ItemStack) = stack.item.toString().endsWith("terracotta")

    private fun isPane(stack: ItemStack) = stack.item.toString().endsWith("stained_glass_pane") || stack.item == Items.GLASS_PANE

    /** A face-down Superpairs card is named "?" (or "Click any button!" and the like). */
    private fun isHidden(stack: ItemStack) = ! stack.isEmpty && HIDDEN_CARD.matches(stack.hoverName.string.removeFormatting().trim())

    private fun isPowerup(stack: ItemStack) = stack.lore.any { it.removeFormatting().contains("powerup", ignoreCase = true) }

    /** A Chronomatron button's color is its name ("Lime", "Red", ...), lit or not. */
    private fun colorOf(stack: ItemStack): String? {
        if (stack.isEmpty || isPane(stack)) return null
        return stack.hoverName.string.removeFormatting().trim().takeIf { it.isNotEmpty() && it.none(Char::isDigit) }
    }

    /** What a card is: its name, or for an enchanted book the enchant (third lore line). */
    private fun pairKey(stack: ItemStack): String {
        val name = stack.hoverName.string.removeFormatting().trim()
        return if (name == "Enchanted Book") stack.lore.getOrNull(2)?.removeFormatting() ?: name else name
    }
}
