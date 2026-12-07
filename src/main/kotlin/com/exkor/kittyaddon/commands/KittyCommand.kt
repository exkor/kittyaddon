package com.exkor.kittyaddon.commands

import com.exkor.kittyaddon.KittyClient
import com.exkor.kittyaddon.config.ConfigManager
import com.exkor.kittyaddon.event.EventBus
import com.exkor.kittyaddon.event.impl.ChatMessageEvent
import com.exkor.kittyaddon.event.impl.DebugFlagEvent
import com.exkor.kittyaddon.init.types.ICommandProvider
import com.exkor.kittyaddon.features.HudEditor
import com.exkor.kittyaddon.utils.*
import com.exkor.kittyaddon.utils.ChatUtils.addColor
import com.mojang.brigadier.arguments.StringArgumentType
import net.minecraft.network.chat.Component

// Subcommands of /kittyaddon (also /ka); KittyAddonCommand adds the menu, drops and kitty ones to the same root
object KittyCommand: ICommandProvider {
    val names = listOf("kittyaddon", "ka").toTypedArray()

    override fun CommandBuilder.command() {
        setName(*names)

        literal("help") {
            runs {
                val helpMenu = StringBuilder()
                this@command.helpEntries().forEach { (usage, desc) ->
                    helpMenu.append("§e/$usage §7- $desc\n")
                }
                ChatUtils.chat(helpMenu.toString().trim())
            }
        }

        literal("hud") {
            description("HUD editor")
            runs { GuiUtils.setScreen(HudEditor.EditorScreen(null)) }
        }

        for (name in listOf("farmkeys", "fk")) literal(name) {
            description("Toggle Farm Keys")
            runs { com.exkor.kittyaddon.features.garden.FarmKeys.toggle() }
        }

        for (name in listOf("greenhouse", "gh")) literal(name) {
            description("Greenhouse layout preview")
            val gh = com.exkor.kittyaddon.features.garden.Greenhouse
            literal("paste") {
                description("Paste a SkyMutations/SkyShards link, a preset or the clipboard onto this greenhouse")
                runs { gh.paste(null) }
                argument("link", StringArgumentType.greedyString()) {
                    suggests { gh.presets().keys }
                    runs { ctx -> gh.paste(StringArgumentType.getString(ctx, "link")) }
                }
            }
            literal("clear") { runs { gh.clear() } }
            literal("presets") {
                description("Edit saved greenhouse layouts")
                runs { GuiUtils.setScreen(com.exkor.kittyaddon.features.garden.GreenhousePresetsScreen(null)) }
            }
            literal("rotate") {
                literal("left") { runs { gh.rotate(true) } }
                literal("right") { runs { gh.rotate(false) } }
            }
            literal("mirror") { runs { gh.mirror() } }
        }

        literal("shortcuts") {
            description("Edit command shortcuts")
            runs { com.exkor.kittyaddon.features.impl.misc.CommandShortcuts.open() }
        }
        literal("update") {
            description("Install the newest KittyAddon")
            runs { com.exkor.kittyaddon.features.impl.misc.AutoUpdater.update() }
        }
        literal("custom") {
            description("Customize your gear")
            val ic = com.exkor.kittyaddon.features.impl.misc.ItemCustomizer
            runs { ic.openScreen(false) }
            literal("renameItem") {
                runs { ic.renameCommand(null) }
                argument("text", StringArgumentType.greedyString()) { runs { ctx -> ic.renameCommand(StringArgumentType.getString(ctx, "text")) } }
            }
            literal("dyeColor") {
                runs { ic.dyeCommand(null) }
                argument("hexCode", StringArgumentType.word()) { runs { ctx -> ic.dyeCommand(StringArgumentType.getString(ctx, "hexCode")) } }
            }
            literal("animatedDye") {
                runs { ic.animatedDyeCommand(null) }
                argument("args", StringArgumentType.greedyString()) { runs { ctx -> ic.animatedDyeCommand(StringArgumentType.getString(ctx, "args")) } }
            }
            literal("armorTrim") {
                runs { ic.trimCommand(null, null) }
                argument("material", StringArgumentType.word()) {
                    suggests { ic.trimIds(true).map { it.path } }
                    argument("pattern", StringArgumentType.word()) {
                        suggests { ic.trimIds(false).map { it.path } }
                        runs { ctx -> ic.trimCommand(StringArgumentType.getString(ctx, "material"), StringArgumentType.getString(ctx, "pattern")) }
                    }
                }
            }
        }

        literal("flips") {
            description("The best bazaar flips right now")
            runs { com.exkor.kittyaddon.features.impl.misc.BazaarFlips.printTop() }
        }

        literal("debug") {
            description("Debug flags")
            runs {
                ChatUtils.modMessage("§7Flags: §f${KittyClient.debugFlags.joinToString(", ")}")
            }

            argument("flag", StringArgumentType.greedyString()) {
                suggests { KittyClient.availableDebugFlags }
                runs { ctx ->
                    StringArgumentType.getString(ctx, "flag").split(Regex("\\s+")).forEach { flag ->
                        val added = if (KittyClient.debugFlags.remove(flag)) false else KittyClient.debugFlags.add(flag)
                        ChatUtils.modMessage(if (added) "§aAdded debug flag: §b$flag" else "§cRemoved debug flag: §b$flag")
                        EventBus.post(if (added) DebugFlagEvent.Add(flag) else DebugFlagEvent.Remove(flag))
                    }
                }
            }
        }

        literal("sim") {
            runs {
                ChatUtils.modMessage("§cInvalid Usage: §f/kittyaddon sim <message>")
            }

            argument("message", StringArgumentType.greedyString()) {
                description("Simulate chat message")
                runs { ctx ->
                    val msg = StringArgumentType.getString(ctx, "message").addColor()
                    ChatUtils.modMessage(msg)
                    EventBus.post(ChatMessageEvent(Component.literal(msg)))
                }
            }
        }

        literal("config") {
            literal("export") {
                runs { com.exkor.kittyaddon.config.SettingsTransfer.export() }
            }
            literal("import") {
                runs { com.exkor.kittyaddon.config.SettingsTransfer.import() }
            }
            literal("load") {
                argument("config", StringArgumentType.string()) {
                    suggests { ConfigManager.getConfigs().keys }
                    runs {
                        val configName = StringArgumentType.getString(it, "config")
                        ConfigManager.changeConfig(configName)
                    }
                }
            }
            literal("create") {
                argument("config", StringArgumentType.string()) {
                    runs {
                        val configName = StringArgumentType.getString(it, "config").removeSuffix(".json")
                        ConfigManager.createConfig(configName)
                    }
                }
            }
            literal("delete") {
                argument("config", StringArgumentType.string()) {
                    suggests { ConfigManager.getConfigs().keys }
                    runs {
                        val configName = StringArgumentType.getString(it, "config").removeSuffix(".json")
                        ConfigManager.deleteConfig(configName)
                    }
                }
            }
        }

    }
}
