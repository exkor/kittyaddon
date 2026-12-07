package com.exkor.kittyaddon.event.impl

import com.exkor.kittyaddon.event.Event
import com.exkor.kittyaddon.utils.render.world.RenderContext

class RenderWorldEvent(val ctx: RenderContext): Event(cancelable = false)