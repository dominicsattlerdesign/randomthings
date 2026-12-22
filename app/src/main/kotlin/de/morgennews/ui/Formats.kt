package de.morgennews.ui

import de.morgennews.core.BERLIN
import java.time.Instant
import java.time.LocalDate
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

    fun today(now: Instant = Instant.now()): String = LocalDate.ofInstant(now, BERLIN).format(day)
}
