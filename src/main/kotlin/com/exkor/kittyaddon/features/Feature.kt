package com.exkor.kittyaddon.features

import com.exkor.kittyaddon.config.ConfigHolder
import com.exkor.kittyaddon.config.SettingProvider
import com.exkor.kittyaddon.event.*
import com.exkor.kittyaddon.event.priority.EventPriority
import com.exkor.kittyaddon.ui.clickgui.enums.CategoryType
import com.exkor.kittyaddon.ui.hud.HudElement
import com.exkor.kittyaddon.ui.hud.HudProvider
import com.exkor.kittyaddon.ui.notification.NotificationManager
import com.exkor.kittyaddon.utils.catch
import com.exkor.kittyaddon.utils.spaceCaps
import net.minecraft.client.gui.GuiGraphicsExtractor

open class Feature(
    val description: String? = null,
    name: String? = null,
    toggled: Boolean = false,
    jsonName: String? = null,
): Shortcuts, SettingProvider, HudProvider {
    val name = name ?: this::class.simpleName.toString().spaceCaps()
    val jsonName = jsonName ?: this.name
    @JvmField var enabled = toggled
    open val category = initCategory()

    override val configSettings = mutableSetOf<ConfigHolder<*>>()
    val listeners = mutableSetOf<EventListener<*>>()
    override val hudElements = mutableSetOf<HudElement>()

    fun initialize() {
        init()
        if (enabled) onEnable() else onDisable()
    }

    open fun init() = Unit
    open fun onEnable() = listeners.forEach(EventListener<*>::register)
    open fun onDisable() = listeners.forEach(EventListener<*>::unregister)

    open fun toggle() {
        enabled = ! enabled
        if (enabled) onEnable() else onDisable()
    }

    protected inline fun <reified T: Event> register(
        priority: EventPriority = EventPriority.NORMAL,
        receiveCancelled: Boolean = false,
        noinline block: EventContext<T>.() -> Unit
    ): EventListener<T> {
        val listener = EventBus.listener<T>(priority, receiveCancelled, block)
        listeners.add(listener)
        return listener
    }

    fun hudElement(
        name: String = this@Feature.jsonName,
        enabled: () -> Boolean = { true },
        shouldDraw: () -> Boolean = { true },
        centered: () -> Boolean = { false },
        render: (GuiGraphicsExtractor, Boolean) -> Pair<Number, Number>
    ) = object: HudElement() {
        override val name = name
        override val centered = centered
        override val toggle get() = this@Feature.enabled && enabled.invoke()
        override val shouldDraw get() = shouldDraw.invoke()
        override fun draw(ctx: GuiGraphicsExtractor, example: Boolean) = render(ctx, example)
    }.also(hudElements::add)

    private fun initCategory(): CategoryType {
        val parts = this::class.java.`package` !!.name.split(".")
        val categoryName = parts[parts.indexOf("impl") + 1].uppercase()
        return catch { CategoryType.valueOf(categoryName) } ?: error("Category does not exist: $categoryName")
    }
}