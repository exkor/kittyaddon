package com.exkor.kittyaddon.utils

import com.exkor.kittyaddon.KittyClient.mc
import com.exkor.kittyaddon.compat.openUri
import net.minecraft.network.protocol.Packet
import java.awt.Color
import java.net.URI

object Utils {
    val favoriteColor = Color(0, 134, 255)

    fun openDiscordLink() = openUri(URI("https://discord.gg/pj9mQGxMxB"))

    fun Packet<*>.send() = mc.connection?.send(this)
}