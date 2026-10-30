package com.exkor.kittyaddon.fm.croesus

/** FishMod's manual loot tracker isn't part of KittyAddon; loot icons are learned without it. */
object LootTrackerStore {
    class Row(val id: String)

    @JvmStatic fun rows(): List<Row> = emptyList()
}
