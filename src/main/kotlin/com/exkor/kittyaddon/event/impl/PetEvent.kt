package com.exkor.kittyaddon.event.impl

import com.exkor.kittyaddon.event.Event
import com.exkor.kittyaddon.utils.PetUtils.Pet

abstract class PetEvent(val pet: Pet?): Event(cancelable = false) {
    class Change(pet: Pet?, val cause: Cause): PetEvent(pet)
    class LevelUp(pet: Pet): PetEvent(pet)

    enum class Cause { SUMMON, DESPAWN, AUTOPET, MENU }
}