package de.morgennews.core

import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

data class WeatherHour(val hour: Int, val temperature: Int, val rain: Int, val code: Int)

/** Das Wetter eines einzigen Tages am Ort des Geräts. Der Ort selbst wird nicht gespeichert. */
data class DayWeather(val date: LocalDate, val now: Int, val code: Int, val min: Int, val max: Int, val rain: Int, val hours: List<WeatherHour>) {
    /** Was vom Tag noch kommt, in Schritten von drei Stunden. */
    fun ahead(hour: Int): List<WeatherHour> = hours.filter { it.hour > hour && it.hour % 3 == 0 }

    /** Regenrisiko für den Rest des Tages. Der Regen vom Vormittag interessiert am Abend nicht mehr. */
    fun rainFrom(hour: Int): Int = hours.filter { it.hour >= hour }.maxOfOrNull { it.rain } ?: rain

    fun encode(): String = (listOf(listOf(date, now, code, min, max, rain)) + hours.map { listOf(it.hour, it.temperature, it.rain, it.code) }).joinToString("\n") { it.joinToString("\t") }

    companion object {
        const val SERVICE = "https://api.open-meteo.com"

        /** Eine Nachkommastelle sind rund zehn Kilometer. Genauer erfährt der Wetterdienst den Ort nicht. */
        fun url(latitude: Double, longitude: Double, service: String = SERVICE): String = String.format(
            Locale.ROOT, "%s/v1/forecast?latitude=%.1f&longitude=%.1f&current=temperature_2m,weather_code" +
                "&hourly=temperature_2m,precipitation_probability,weather_code&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=1", service, latitude, longitude,
        )

        /** `null`, wenn die Antwort keine Vorhersage ist. */
        fun parse(json: String): DayWeather? {
            val all = parseJson(json)
            val day = all["daily"]
            fun daily(key: String) = day[key].list().firstOrNull().number()?.roundToInt()
            val hourly = all["hourly"]
            val times = hourly["time"].list().map { it.text().orEmpty() }
            fun hour(key: String, i: Int) = hourly[key].list().getOrNull(i).number()?.roundToInt()
            return DayWeather(
                day["time"].list().firstOrNull().text()?.let { try { LocalDate.parse(it) } catch (_: java.time.DateTimeException) { null } } ?: return null,
                all["current"]["temperature_2m"].number()?.roundToInt() ?: return null, all["current"]["weather_code"].number()?.toInt() ?: daily("weather_code") ?: return null,
                daily("temperature_2m_min") ?: return null, daily("temperature_2m_max") ?: return null, daily("precipitation_probability_max") ?: 0,
                times.mapIndexedNotNull { i, time ->
                    WeatherHour(time.substringAfter('T').take(2).toIntOrNull() ?: return@mapIndexedNotNull null, hour("temperature_2m", i) ?: return@mapIndexedNotNull null, hour("precipitation_probability", i) ?: 0, hour("weather_code", i) ?: 0)
                },
            )
        }

        fun decode(text: String): DayWeather? = try {
            val lines = text.split('\n').map { it.split('\t') }
            val (now, code, min, max, rain) = lines[0].drop(1).map(String::toInt)
            DayWeather(LocalDate.parse(lines[0][0]), now, code, min, max, rain, lines.drop(1).map { (h, t, r, c) -> WeatherHour(h.toInt(), t.toInt(), r.toInt(), c.toInt()) })
        } catch (_: RuntimeException) { null }

        /** Wetterschlüssel der Weltorganisation für Meteorologie. */
        fun describe(code: Int): String = when (code) {
            0 -> "Klar"
            1 -> "Überwiegend klar"
            2 -> "Teils bewölkt"
            3 -> "Bedeckt"
            45, 48 -> "Nebel"
            51, 53, 55 -> "Nieselregen"
            56, 57, 66, 67 -> "Gefrierender Regen"
            61 -> "Leichter Regen"
            63 -> "Regen"
            65 -> "Starker Regen"
            71 -> "Leichter Schneefall"
            73, 77 -> "Schneefall"
            75 -> "Starker Schneefall"
            80, 81, 82 -> "Regenschauer"
            85, 86 -> "Schneeschauer"
            95, 96, 99 -> "Gewitter"
            else -> "Wechselhaft"
        }

        fun symbol(code: Int, night: Boolean = false): String = when (code) {
            0, 1 -> if (night) "🌙" else "☀️"
            2 -> if (night) "☁️" else "⛅"
            3 -> "☁️"
            45, 48 -> "🌫️"
            71, 73, 75, 77, 85, 86 -> "🌨️"
            95, 96, 99 -> "⛈️"
            in 51..82 -> "🌧️"
            else -> "☁️"
        }
    }
}
