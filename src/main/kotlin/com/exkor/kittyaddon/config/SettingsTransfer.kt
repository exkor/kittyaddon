package com.exkor.kittyaddon.config

import com.exkor.kittyaddon.KittyClient.mc
import com.exkor.kittyaddon.features.FmConfig
import com.exkor.kittyaddon.utils.ChatUtils
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Shares every KittyAddon setting as one string: the menu's options, the drop and cat settings and HUD positions,
 * gzipped and base64'd for the clipboard.
 */
object SettingsTransfer {
    private const val PREFIX = "KittyAddon:"

    fun export() {
        KittyConfig.save()
        ConfigManager.save()
        val root = JsonObject()
        root.addProperty("format", 1)
        root.add("kittyaddon", JsonParser.parseString(Files.readString(KittyConfig.FILE)))
        if (Files.exists(FmConfig.file)) root.add("features", JsonParser.parseString(Files.readString(FmConfig.file)))
        root.add("config", ConfigManager.snapshot())

        val bytes = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(root.toString().toByteArray()) } }.toByteArray()
        mc.keyboardHandler.clipboard = PREFIX + Base64.getEncoder().encodeToString(bytes)
        ChatUtils.modMessage("&aCopied all your settings to the clipboard. Share it and load it with &f/kittyaddon config import&a.")
    }

    fun import() {
        val text = mc.keyboardHandler.clipboard.trim()
        if (! text.startsWith(PREFIX)) return ChatUtils.modMessage("&cCopy a KittyAddon settings string (from /kittyaddon config export) first.")
        val root = runCatching {
            val bytes = Base64.getDecoder().decode(text.removePrefix(PREFIX))
            JsonParser.parseString(GZIPInputStream(bytes.inputStream()).use { String(it.readBytes()) }).asJsonObject
        }.getOrElse { return ChatUtils.modMessage("&cThat settings string is broken or cut off.") }

        runCatching {
            root.get("kittyaddon")?.let {
                Files.writeString(KittyConfig.FILE, it.toString())
                KittyConfig.load()
            }
            root.get("features")?.let {
                Files.createDirectories(FmConfig.file.parent)
                Files.writeString(FmConfig.file, it.toString())
                FmConfig.load()
            }
            root.getAsJsonObject("config")?.let(ConfigManager::apply)
            KittyConfig.save()
        }.onFailure {
            return ChatUtils.modMessage("&cCouldn't load those settings: ${it.message}")
        }
        ChatUtils.modMessage("&aLoaded the settings from your clipboard.")
    }
}
