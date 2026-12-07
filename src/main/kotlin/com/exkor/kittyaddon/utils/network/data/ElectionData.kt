package com.exkor.kittyaddon.utils.network.data

data class ElectionData(val mayor: Mayor, val minister: Minister? = null) {
    data class Mayor(val name: String, val perks: List<Perk> = emptyList())
    data class Minister(val name: String, val perk: Perk)
    data class Perk(val name: String, val description: String)

    /** Whether the mayor or the minister has this perk, e.g. "Pest Eradicator". */
    fun hasPerk(name: String) = mayor.perks.any { it.name.equals(name, true) } || minister?.perk?.name.equals(name, true)

    companion object {
        val empty by lazy { ElectionData(Mayor("")) }
    }
}