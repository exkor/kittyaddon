package com.exkor.kittyaddon.features.impl.misc

import com.exkor.kittyaddon.config.types.ButtonSetting
import com.exkor.kittyaddon.config.types.SliderSetting
import com.exkor.kittyaddon.event.impl.ActionBarMessageEvent
import com.exkor.kittyaddon.event.impl.WorldChangeEvent
import com.exkor.kittyaddon.features.Feature
import com.exkor.kittyaddon.utils.ChatUtils.removeFormatting
import com.exkor.kittyaddon.utils.location.LocationUtils
import com.exkor.kittyaddon.utils.render.Render2D.drawString
import com.exkor.kittyaddon.utils.render.RenderHelper.width
import java.util.Locale

/**
 * Skill XP per hour, from the "+12.5 Farming (1,234/5,000)" bit of the action bar, for the skill you're training.
 * With exact XP shown (Hypixel's skill display setting) it also says how long until the next level.
 */
object SkillTracker: Feature("Shows XP per hour for the skill you're training, and time to the next level.") {
    private val pauseAfter by SliderSetting("Pause After", 60, 15, 300, 15).withDescription("Seconds without XP before the timer pauses.")
    private val reset by ButtonSetting("Reset Session") { sessions.clear(); current = null }

    // "+1.1 Mining (48.39%)" or "+6.3 Foraging (24/750)"
    private val PERCENT = Regex("""\+([\d.,]+) ([A-Z][a-z]+) \(([\d.,]+)%\)""")
    private val EXACT = Regex("""\+([\d.,]+) ([A-Z][a-z]+) \(([\d.,]+)/([\d.,]+[kKmMbB]?)\)""")

    private class Session(val skill: String) {
        var xp = 0.0
        var activeMs = 0L
        var lastGainMs = 0L
        var lastTickMs = 0L
        var progress: String? = null
        var left: Double? = null
    }

    private val sessions = HashMap<String, Session>()
    private var current: Session? = null
    private var lastSeen: String? = null

    override fun init() {
        register<WorldChangeEvent> { lastSeen = null }

        register<ActionBarMessageEvent> {
            if (! LocationUtils.inSkyblock) return@register
            val text = event.unformattedText.removeFormatting()
            val exact = EXACT.find(text)
            val percent = if (exact == null) PERCENT.find(text) else null
            val match = exact ?: percent ?: return@register
            // The same gain stays on the action bar for a few seconds: only count it when it changes
            if (match.value == lastSeen) return@register
            lastSeen = match.value
            val gained = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return@register
            val skill = match.groupValues[2]
            val now = System.currentTimeMillis()
            val session = sessions.getOrPut(skill) { Session(skill) }
            tick(session, now)
            session.xp += gained
            session.lastGainMs = now
            if (exact != null) {
                val have = number(exact.groupValues[3])
                val need = number(exact.groupValues[4])
                session.progress = "${exact.groupValues[3]}/${exact.groupValues[4]}"
                session.left = if (need > have) need - have else null
            } else {
                session.progress = "${percent!!.groupValues[3]}%"
                session.left = null
            }
            current = session
        }

        hudElement("Skill Tracker", shouldDraw = { LocationUtils.inSkyblock && current != null }) { ctx, example ->
            val lines = if (example) listOf("§b§lFarming §7+1.2M XP", "§7Per hour §a842k", "§7Progress §f2.1M/4.0M", "§7Next level in §f2h 14m")
            else lines()
            var y = 0f
            var width = 0f
            for (line in lines) {
                ctx.drawString(line, 0, y)
                width = maxOf(width, line.width().toFloat())
                y += 10
            }
            width to y
        }
    }

    /** Adds time to a session while it's active (XP within the pause window). */
    private fun tick(s: Session, now: Long) {
        if (s.lastTickMs > 0 && now - s.lastGainMs < pauseAfter.value * 1000L) s.activeMs += now - s.lastTickMs
        s.lastTickMs = now
    }

    private fun lines(): List<String> {
        val s = current ?: return emptyList()
        val now = System.currentTimeMillis()
        tick(s, now)
        val paused = now - s.lastGainMs > pauseAfter.value * 1000L
        val hours = s.activeMs / 3_600_000.0
        val perHour = if (hours > 1.0 / 120) s.xp / hours else null
        return buildList {
            add("§b§l${s.skill} §7+${compact(s.xp)} XP" + if (paused) " §8(paused)" else "")
            add("§7Per hour " + (perHour?.let { "§a${compact(it)}" } ?: "§8..."))
            s.progress?.let { add("§7Progress §f$it") }
            val left = s.left
            if (left != null && perHour != null && perHour > 0) add("§7Next level in §f${duration(left / perHour * 3_600_000)}")
        }
    }

    private fun number(s: String): Double {
        val base = s.dropLastWhile { it.isLetter() }.replace(",", "").toDoubleOrNull() ?: return 0.0
        return base * when (s.last().lowercaseChar()) { 'k' -> 1e3; 'm' -> 1e6; 'b' -> 1e9; else -> 1.0 }
    }

    private fun compact(n: Double) = when {
        n >= 1e9 -> String.format(Locale.ROOT, "%.2fB", n / 1e9)
        n >= 1e6 -> String.format(Locale.ROOT, "%.2fM", n / 1e6)
        n >= 1e3 -> String.format(Locale.ROOT, "%.1fk", n / 1e3)
        else -> String.format(Locale.ROOT, "%.1f", n)
    }

    private fun duration(ms: Double): String {
        val minutes = (ms / 60_000).toLong()
        return when {
            minutes >= 60 * 24 -> "${minutes / 1440}d ${minutes / 60 % 24}h"
            minutes >= 60 -> "${minutes / 60}h ${minutes % 60}m"
            else -> "${minutes}m"
        }
    }
}
