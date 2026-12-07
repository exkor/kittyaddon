package com.exkor.kittyaddon.features.mining

import com.exkor.kittyaddon.features.Events
import com.exkor.kittyaddon.features.HudEditor
import com.exkor.kittyaddon.features.TabListCache
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.event.player.UseItemCallback
import net.minecraft.client.Minecraft
import net.minecraft.world.InteractionResult
import com.exkor.kittyaddon.features.mining.MiningSettings as S

// Fiesta Flask (Cole's Mining Fiesta consumable): 60 min effect that only counts down while a Mining Fiesta is running.
// Started from chat or from using the item; synced from the tab list's Active Effects when Hypixel shows it there.
object FiestaFlask {

    const val DURATION_MS = 60 * 60 * 1000L

    private val CONSUMED = Regex("""Fiesta Flask.*\b(consumed|drank|drink|used|gained|activated|applied)\b|\b(consumed|drank|drink|used|gained|activated|applied)\b.*Fiesta Flask""", RegexOption.IGNORE_CASE)
    private val EXPIRED = Regex("""Fiesta Flask.*\b(expired|wore off|worn off|ran out|ended)\b""", RegexOption.IGNORE_CASE)
    // "Fiesta Flask I 59:12", "Fiesta Flask I 1:00:00", "Fiesta Flask I 59m 12s"
    private val TAB = Regex("""Fiesta Flask(?: [IVX]+)?\s+(.+)$""")

    private var lastTickMs = 0L
    private var fiestaActive = false
    private var warned = false
    private var tick = 0

    fun init() {
        Events.ON_GAME_MESSAGE.register { text ->
            if (!S.miningFiestaFlask) return@register false
            val s = Mining.strip(text.string).trim()
            if (playerChat(s)) return@register false
            when {
                EXPIRED.containsMatchIn(s) -> expire()
                CONSUMED.containsMatchIn(s) && S.miningFiestaFlaskMs <= 0 -> { start(); MiningProfitTracker.onFiestaFlask() }
            }
            false
        }
        UseItemCallback.EVENT.register(UseItemCallback { player, level, hand ->
            // Only one can be active, so a use while the timer runs is ignored
            if (S.miningFiestaFlask && level.isClientSide && S.miningFiestaFlaskMs <= 0 &&
                player.getItemInHand(hand).hoverName.string.contains("Fiesta Flask")) { start(); MiningProfitTracker.onFiestaFlask() }
            InteractionResult.PASS
        })
        ClientTickEvents.END_CLIENT_TICK.register { mc -> onTick(mc) }

        MiningHuds.reg("Fiesta Flask", "mining_fiesta_flask", 110, 10,
            { S.miningFiestaFlaskHudX }, { S.miningFiestaFlaskHudX = it }, { S.miningFiestaFlaskHudY }, { S.miningFiestaFlaskHudY = it },
            { S.miningFiestaFlaskHudScale }, { S.miningFiestaFlaskHudScale = it },
            { S.miningFiestaFlask && S.miningFiestaFlaskMs > 0 && (!S.miningFiestaFlaskOnlyMining || Mining.inMiningIsland() || HudEditor.isOpen()) },
            { S.miningFiestaFlask }) {
            val time = format(if (HudEditor.isOpen() && S.miningFiestaFlaskMs <= 0) DURATION_MS else S.miningFiestaFlaskMs)
            listOf("§6Fiesta Flask: §e$time" + if (fiestaActive) "" else " §7(paused)")
        }
    }

    // Someone talking about a flask ("Party > [MVP+] Name: used a Fiesta Flask") isn't the server telling you that you used one
    private val CHANNEL = Regex("""^(Party|Guild|Co-op|Officer|From|To) [>:]?""")
    private fun playerChat(s: String) = CHANNEL.containsMatchIn(s) || s.substringBefore("Fiesta Flask").contains(": ")

    fun start() {
        S.miningFiestaFlaskMs = DURATION_MS
        warned = false
    }

    fun expire() {
        val wasActive = S.miningFiestaFlaskMs > 0
        S.miningFiestaFlaskMs = 0
        if (wasActive && S.miningFiestaFlaskTitle) Mining.title("§c§lFiesta Flask Expired!", "", 2500, true)
    }

    private fun onTick(mc: Minecraft) {
        val now = System.currentTimeMillis()
        val dt = if (lastTickMs == 0L) 0L else (now - lastTickMs).coerceIn(0, 5000)  // cap so lag spikes or alt-tabbing don't eat time
        lastTickMs = now
        if (mc.player == null || !S.miningFiestaFlask) return

        if (tick++ % 20 == 0) {
            fiestaActive = Mining.fiestaActive
            // Hypixel's own timer wins when the tab list shows it
            tabRemaining()?.let { S.miningFiestaFlaskMs = it }
        }

        if (S.miningFiestaFlaskMs <= 0 || !fiestaActive) return
        S.miningFiestaFlaskMs -= dt
        val warnMs = S.miningFiestaFlaskWarnMin * 60_000L
        if (!warned && warnMs > 0 && S.miningFiestaFlaskMs in 1..warnMs) {
            warned = true
            if (S.miningFiestaFlaskTitle) Mining.title("§6Fiesta Flask", "§e${S.miningFiestaFlaskWarnMin}m left", 2000, true)
        }
        if (S.miningFiestaFlaskMs <= 0) expire()
    }

    private fun tabRemaining(): Long? {
        for (e in TabListCache.entries) {
            val m = TAB.find(e.stripped.trim()) ?: continue
            return parse(m.groupValues[1]) ?: continue
        }
        return null
    }

    // "59:12" / "1:00:00" / "59m 12s" / "1h 2m" -> ms
    fun parse(s: String): Long? {
        val t = s.trim()
        if (t.matches(Regex("""\d+(:\d{1,2}){1,2}"""))) return t.split(':').fold(0L) { acc, p -> acc * 60 + p.toLong() } * 1000
        val units = Regex("""(\d+)\s*([hms])""").findAll(t).toList()
        if (units.isEmpty()) return null
        return units.sumOf { m -> m.groupValues[1].toLong() * when (m.groupValues[2]) { "h" -> 3600L; "m" -> 60L; else -> 1L } } * 1000
    }

    private fun format(ms: Long): String {
        val total = (ms.coerceAtLeast(0) + 999) / 1000
        return "%d:%02d".format(total / 60, total % 60)
    }
}
