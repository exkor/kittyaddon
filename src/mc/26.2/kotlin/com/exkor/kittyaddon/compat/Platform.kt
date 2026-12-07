package com.exkor.kittyaddon.compat

import java.net.URI

fun openUri(uri: URI) = net.minecraft.util.Util.getPlatform().openUri(uri)
