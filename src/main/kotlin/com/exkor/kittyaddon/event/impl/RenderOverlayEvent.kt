package com.exkor.kittyaddon.event.impl

import com.exkor.kittyaddon.event.Event
import net.minecraft.client.gui.GuiGraphicsExtractor

class RenderOverlayEvent(val context: GuiGraphicsExtractor): Event(cancelable = false)