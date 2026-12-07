package com.exkor.kittyaddon.event.impl

import com.exkor.kittyaddon.event.Event

class MessageSentEvent(var message: String, val isCommand: Boolean): Event(cancelable = true)