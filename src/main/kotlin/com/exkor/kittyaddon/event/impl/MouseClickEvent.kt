package com.exkor.kittyaddon.event.impl

import com.exkor.kittyaddon.event.Event

class MouseClickEvent(val button: Int, val action: Int, val modifiers: Int): Event(true)