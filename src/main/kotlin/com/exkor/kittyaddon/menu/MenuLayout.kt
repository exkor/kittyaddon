package com.exkor.kittyaddon.menu

import com.exkor.kittyaddon.features.Feature
import com.exkor.kittyaddon.ui.clickgui.enums.CategoryType

/**
 * Which menu tab every feature goes in, sorted by what it's for. Features are filed under a topic (the constants below);
 * related topics share a tab, listed one topic after another.
 */
object MenuLayout {
    const val GENERAL = "General"
    const val DUNGEONS = "Dungeons"
    const val HUD = "HUD & Overlays"
    const val VISUALS = "Visuals"
    const val COSMETICS = "Cosmetics"
    const val DROPS = "Drops"
    const val FISHING = "Fishing"
    const val SLAYER = "Slayer"
    const val FARMING = "Farming"
    const val EXTRAS = "Extras"

    /** Topics in the order their features are listed; the island ones go between Slayer and Farming. */
    val TOPICS = listOf(GENERAL, EXTRAS, DUNGEONS, HUD, VISUALS, COSMETICS, DROPS, FISHING, SLAYER,
        "Diana", "Mining", "Kuudra", "Rift", FARMING)

    /** Topics that share a tab with another one. */
    private val SHARED = mapOf(EXTRAS to GENERAL, COSMETICS to VISUALS, FISHING to DROPS)

    fun tab(topic: String): String = SHARED[topic] ?: topic

    /** Tabs in sidebar order. */
    val TABS: List<String> get() = TOPICS.map(::tab).distinct()

    val SUBTITLES = mapOf(
        GENERAL to "Menu options & extras",
        DUNGEONS to "Case openings & chest profit",
        HUD to "On-screen elements",
        VISUALS to "World, cosmetics, level & emblem",
        DROPS to "Rare drops, sea creatures & trophy fish",
        SLAYER to "Slayer boss helpers",
        "Diana" to "Mythological event tools",
        "Mining" to "Mines, Hollows & Glacite",
        "Kuudra" to "Crimson Isle boss run tools",
        "Rift" to "Rift dimension helpers",
        FARMING to "Garden farming tools",
    )

    // Kitty modules whose category doesn't say where they belong
    private val MODULES = mapOf("ClickGUI" to GENERAL, "DropLog" to DROPS)

    private val MODULE_CATEGORIES = mapOf(
        "Client" to GENERAL, "Render" to COSMETICS, "World" to VISUALS, "HUD" to HUD, "Dungeons" to DUNGEONS,
        "Farming" to FARMING, "Slayer" to SLAYER, "Fishing" to FISHING, "Drops" to DROPS,
    )

    // Features by class name
    private val FEATURES: Map<String, String> = buildMap {
        fun tab(tab: String, vararg names: String) = names.forEach { put(it, tab) }
        tab(VISUALS, "LevelEmblem")
        tab(GENERAL, "AutoUpdater", "CommandShortcuts", "ToggleSprint")
        tab(COSMETICS, "ItemCustomizer", "CosmeticsSync")
        tab(FISHING, "FishingProfit")
        tab(EXTRAS, "ExperimentSolvers", "MinionHelper", "BestiaryTracker", "ItemPrices", "BazaarFlips", "AuctionHelper", "SkillTracker")
    }

    private val CATEGORIES = mapOf(
        CategoryType.GENERAL to GENERAL, CategoryType.DUNGEON to DUNGEONS, CategoryType.FLOOR7 to DUNGEONS,
        CategoryType.VISUAL to VISUALS, CategoryType.MISC to EXTRAS, CategoryType.DEV to EXTRAS,
    )

    fun topicFor(moduleName: String, categoryTitle: String): String =
        MODULES[moduleName] ?: MODULE_CATEGORIES[categoryTitle] ?: GENERAL

    fun topicFor(feature: Feature): String = FEATURES[feature::class.java.simpleName] ?: CATEGORIES[feature.category] ?: EXTRAS

    /** The island columns are their own topic, except Garden which is Farming. */
    fun topicForIsland(columnName: String): String = if (columnName == "Garden") FARMING else columnName
}
