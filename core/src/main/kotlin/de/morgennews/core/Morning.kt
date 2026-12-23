package de.morgennews.core

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** Wann die Morgenausgabe kommt und was sie enthält. */
data class MorningSettings(
    val enabled: Boolean = true,
    val weekday: LocalTime = LocalTime.of(6, 30),
    val weekend: LocalTime = LocalTime.of(6, 30),
    val onlyGoodNews: Boolean = false,
)

/** Rechnet in deutscher Zeit, auch über die Zeitumstellung hinweg. */
object MorningPlan {
    val LEAD: Duration = Duration.ofMinutes(45)

    /** So lange wird eine verpasste Benachrichtigung nach einem Neustart noch nachgeholt. */
    val GRACE: Duration = Duration.ofHours(3)

    fun on(date: LocalDate, settings: MorningSettings): Instant {
        val weekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
        return date.atTime(if (weekend) settings.weekend else settings.weekday).atZone(BERLIN).toInstant()
    }

    fun next(now: Instant, settings: MorningSettings): Instant {
        val today = now.atZone(BERLIN).toLocalDate()
        return on(today, settings).takeIf { it > now } ?: on(today.plusDays(1), settings)
    }

    /** @return die heutige Uhrzeit, wenn die Benachrichtigung dazu verpasst wurde und sich noch lohnt */
    fun missed(now: Instant, settings: MorningSettings, lastShown: Instant?): Instant? {
        val today = now.atZone(BERLIN).toLocalDate()
        if (lastShown?.atZone(BERLIN)?.toLocalDate() == today) return null
        return on(today, settings).takeIf { it <= now && now <= it + GRACE }
    }
}

/** Der Text der Benachrichtigung. */
data class Briefing(val title: String, val headlines: List<String>, val goodNews: String?, val opens: Section) {
    companion object {
        private const val HEADLINES = 5

        fun of(edition: Edition, onlyGoodNews: Boolean, hideResults: Boolean): Briefing {
            fun title(story: Story) = (if (hideResults) Spoilers.cover(story.lead)?.title else null) ?: story.lead.title
            val good = edition.sections[Section.GOOD_NEWS].orEmpty()
            if (onlyGoodNews) {
                val titles = good.take(HEADLINES).map(::title)
                return Briefing(titles.firstOrNull() ?: "Guten Morgen!", titles, null, Section.GOOD_NEWS)
            }
            val top = edition.top.take(HEADLINES)
            val shown = top.mapTo(HashSet()) { it.lead.id }
            val one = (edition.today[Section.GOOD_NEWS].orEmpty() + good).firstOrNull { it.lead.id !in shown }
            // Zwei verdeckte Meldungen können gleich heißen. Einmal genügt.
            val titles = top.map(::title).distinct()
            return Briefing(titles.firstOrNull() ?: "Guten Morgen!", titles, one?.let(::title), Section.HEUTE)
        }
    }
}
