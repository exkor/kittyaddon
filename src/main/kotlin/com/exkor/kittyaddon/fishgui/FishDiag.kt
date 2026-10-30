package com.exkor.kittyaddon.fishgui

import com.exkor.kittyaddon.KittyAddon

/** Error logging for the menu code (FishMod's FishDiag, reduced to the log). */
object FishDiag {
    @JvmField val LOGGER = KittyAddon.LOGGER

    @JvmStatic
    fun fail(code: String, message: String) = fail(code, message, null)

    @JvmStatic
    fun fail(code: String, message: String, t: Throwable?) {
        if (t != null) LOGGER.warn("[menu {}] {}", code, message, t) else LOGGER.warn("[menu {}] {}", code, message)
    }

    inline fun check(ok: Boolean, code: String, message: () -> String): Boolean {
        if (!ok) fail(code, message())
        return ok
    }

    inline fun <T> notNull(value: T?, code: String, message: () -> String): T? {
        if (value == null) fail(code, message())
        return value
    }

    inline fun <T> guard(code: String, message: String, block: () -> T): T? =
        try { block() } catch (t: Throwable) { fail(code, message, t); null }
}
