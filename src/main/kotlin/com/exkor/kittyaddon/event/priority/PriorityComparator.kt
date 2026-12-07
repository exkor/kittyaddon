package com.exkor.kittyaddon.event.priority

import com.exkor.kittyaddon.event.EventListener

object PriorityComparator: Comparator<EventListener<*>> {
    override fun compare(o1: EventListener<*>, o2: EventListener<*>): Int =
        o1.priority.ordinal - o2.priority.ordinal
}