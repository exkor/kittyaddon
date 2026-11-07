package com.exkor.kittyaddon.features.croesus

/** There's no manual loot tracker; loot icons are learned without it. */
object LootTrackerStore {
    class Row(val id: String)

    @JvmStatic fun rows(): List<Row> = emptyList()
}
