package de.morgennews.ui

import de.morgennews.core.BERLIN
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

object Formats {
    private val time = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN)
    private val day = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN)
    private val short = DateTimeFormatter.ofPattern("d. MMM, HH:mm", Locale.GERMAN)

    fun moment(millis: Long, now: Instant = Instant.now()): String {
        val local = Instant.ofEpochMilli(millis).atZone(BERLIN)
        val today = now.atZone(BERLIN).toLocalDate()
        return when (local.toLocalDate()) {
            today -> "heute, ${local.format(time)}"
            today.minusDays(1) -> "gestern, ${local.format(time)}"
            else -> local.format(short)
        }
    }

    /** Zeitpunkt ohne „heute“ oder „gestern“, für Texte, die lange unverändert stehen bleiben. */
    fun stamp(millis: Long): String = Instant.ofEpochMilli(millis).atZone(BERLIN).format(short)

    fun clock(millis: Long): String = Instant.ofEpochMilli(millis).atZone(BERLIN).format(time)
    fun clock(value: java.time.LocalTime): String = value.format(time)

    fun today(now: Instant = Instant.now()): String = now.atZone(BERLIN).format(day)

    /** Alter in Worten: „20 Minuten“, „1 Stunde“, „3 Tage“. */
    fun age(millis: Long, now: Instant = Instant.now()): String {
        val minutes = ((now.toEpochMilli() - millis) / 60_000).coerceAtLeast(1)
        fun count(n: Long, one: String, many: String) = "$n ${if (n == 1L) one else many}"
        return when {
            minutes < 60 -> count(minutes, "Minute", "Minuten")
            minutes < 48 * 60 -> count(minutes / 60, "Stunde", "Stunden")
            else -> count(minutes / (24 * 60), "Tag", "Tage")
        }
    }

    /** Wann ein amerikanisches Spiel nach deutscher Zeit war: „in der Nacht auf Dienstag“ oder „am Freitag“. */
    fun gameDay(end: Long): String {
        val time = Instant.ofEpochMilli(end).atZone(BERLIN)
        val day = time.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.GERMAN)
        return if (time.hour < 12) "in der Nacht auf $day" else "am $day"
    }
}
