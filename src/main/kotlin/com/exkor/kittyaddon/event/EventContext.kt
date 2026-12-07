package com.exkor.kittyaddon.event

class EventContext<T: Event>(val event: T, var listener: EventListener<T>)