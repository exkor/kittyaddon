package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.config.PogObject
import com.exkor.kittyaddon.config.types.ButtonSetting
import com.exkor.kittyaddon.event.impl.MessageSentEvent
import com.exkor.kittyaddon.features.Feature
import com.exkor.kittyaddon.utils.location.LocationUtils
import com.google.gson.JsonParser
import net.minecraft.client.Minecraft

/**
 * Short commands for long ones, as NoammAddons has them: /h runs /warp hub, /sb runs /gfs superboom_tnt 64. Anything
 * typed after the shortcut is added on. Only on Hypixel, where they're meant for. Edit them with /ka shortcuts.
 */
object CommandShortcuts: Feature("Short commands for long ones, like /h for /warp hub. Edit them with /ka shortcuts.", name = "Command Shortcuts") {
    private val edit by ButtonSetting("Edit Shortcuts") { open() }

    private val data = PogObject("command_shortcuts", defaults())

    /** The shortcuts a new install starts with. */
    fun defaults(): LinkedHashMap<String, String> {
        val text = javaClass.getResourceAsStream("/assets/kittyaddon/command_shortcuts.json")?.reader()?.readText() ?: return LinkedHashMap()
        return JsonParser.parseString(text).asJsonObject.entrySet().associateTo(LinkedHashMap()) { it.key to it.value.asString }
    }

    fun all(): Map<String, String> = data.get()

    fun put(shortcut: String, command: String) { data.get()[shortcut] = command; data.save() }
    fun remove(shortcut: String) { data.get().remove(shortcut); data.save() }
    fun reset() = data.set(defaults())

    override fun init() {
        register<MessageSentEvent> {
            if (!event.isCommand || !LocationUtils.onHypixel) return@register
            val name = event.message.substringBefore(' ')
            val target = data.get()[name.lowercase()] ?: return@register
            event.message = target + event.message.substring(name.length)
        }
    }

    fun open() {
        val mc = Minecraft.getInstance()
        val parent = mc.gui.screen()?.takeIf { it !is net.minecraft.client.gui.screens.ChatScreen }
        mc.schedule { mc.gui.setScreen(CommandShortcutsScreen(parent)) }
    }
}
