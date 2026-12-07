@file:Suppress("UNCHECKED_CAST")

package com.exkor.kittyaddon.init

import com.exkor.kittyaddon.KittyClient
import com.exkor.kittyaddon.KittyClient.mc
import com.exkor.kittyaddon.commands.CommandBuilder
import com.exkor.kittyaddon.config.ConfigManager
import com.exkor.kittyaddon.event.EventBus.register
import com.exkor.kittyaddon.event.impl.RenderOverlayEvent
import com.exkor.kittyaddon.features.Feature
import com.exkor.kittyaddon.features.FeatureManager
import com.exkor.kittyaddon.init.types.*
import com.exkor.kittyaddon.features.HudEditor
import com.exkor.kittyaddon.menu.FeatureColumns
import com.exkor.kittyaddon.ui.utils.Resolution
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.github.classgraph.*
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import kotlin.system.measureTimeMillis

class ClassGraphInitializer {
    private val classLoader = Thread.currentThread().contextClassLoader

    fun initAll() = ClassGraph().enableClassInfo().ignoreClassVisibility().apply {
        acceptPackages(KittyClient::class.java.`package`.name)
        enableClassLoaders(classLoader)
    }.scan().use { scan ->
        val time = measureTimeMillis {
            scan.registerSelfInits()
            scan.registerCustomMenus()
            scan.registerCommands()
            scan.registerFeatures()
        }

        KittyClient.logger.info("${this::class.simpleName} initialized in $time ms.")
    }

    private fun ScanResult.registerSelfInits() {
        getAllClassesImplementing(ISelfInit::class.java).forEach { ci ->
            (ci.getInstance<ISelfInit>()).init()
        }
    }

    private fun ScanResult.registerCustomMenus() {
        getAllClassesImplementing(ICustomMenu::class.java).forEach { ci ->
            ModCompatibility.customMenus.add(ci.getInstance())
        }
    }

    private fun ScanResult.registerCommands() {
        val providers = getAllClassesImplementing(ICommandProvider::class.java).map { it.getInstance<ICommandProvider>() }

        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            CommandBuilder.clear()
            providers.forEach { provider ->
                val commandBuilder = CommandBuilder()
                with(provider) { commandBuilder.command() }

                commandBuilder.build().forEach { root ->
                    dispatcher.register(root as LiteralArgumentBuilder<FabricClientCommandSource>)
                }
            }
        }
    }

    private fun ScanResult.registerFeatures() {
        getAllSubclasses(Feature::class.java).forEach { classInfo ->
            val feature = classInfo.getInstance<Feature>().apply(Feature::initialize)
            FeatureManager.hudElements.addAll(feature.hudElements)
            FeatureManager.features.add(feature)
        }

        ConfigManager.load()
        FeatureColumns.registerHuds()

        register<RenderOverlayEvent> {
            if (HudEditor.isOpen()) return@register

            Resolution.push(event.context)
            FeatureManager.hudElements.forEach { if (it.shouldDraw) it.renderElement(event.context, false) }
            Resolution.pop(event.context)
        }
    }

    private fun <T> ClassInfo.getInstance() = Class.forName(name, true, classLoader).getDeclaredField("INSTANCE").get(null) as T
}