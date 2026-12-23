package de.morgennews.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import de.morgennews.core.Briefing
import de.morgennews.core.MorningSettings
import de.morgennews.core.Section
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Kleine Einstellungen und Zustände. Bleibt auf dem Gerät. */
class Settings(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("einstellungen") })

    /** Welche Meldungen beim letzten Besuch einer Sparte dort standen, als kurze Prüfwerte. */
    val visited: Flow<Map<Section, Set<String>>> = store.data.map { data -> Section.entries.associateWith { data[key(it)].orEmpty() } }

    suspend fun markVisited(section: Section, ids: Collection<String>) {
        store.edit { it[key(section)] = ids.mapTo(HashSet(), ::fingerprint) }
    }

    /** „Ergebnisse verbergen“ */
    val hideResults: Flow<Boolean> = store.data.map { it[HIDE_RESULTS] ?: false }

    suspend fun setHideResults(hide: Boolean) {
        store.edit { it[HIDE_RESULTS] = hide }
    }

    /** Uhrzeiten und Inhalt der Morgenausgabe */
    val morning: Flow<MorningSettings> = store.data.map { data ->
        val standard = MorningSettings()
        MorningSettings(
            data[MORNING] ?: standard.enabled,
            data[WEEKDAY]?.let { LocalTime.ofSecondOfDay(it * 60L) } ?: standard.weekday,
            data[WEEKEND]?.let { LocalTime.ofSecondOfDay(it * 60L) } ?: standard.weekend,
            data[ONLY_GOOD] ?: standard.onlyGoodNews,
        )
    }.distinctUntilChanged()

    suspend fun setMorning(morning: MorningSettings) {
        store.edit {
            it[MORNING] = morning.enabled
            it[WEEKDAY] = morning.weekday.toSecondOfDay() / 60
            it[WEEKEND] = morning.weekend.toSecondOfDay() / 60
            it[ONLY_GOOD] = morning.onlyGoodNews
        }
    }

    /** Eine gezeigte Morgenausgabe: wann sie kommen sollte und wann sie kam. */
    data class Delivery(val planned: Long, val shown: Long)

    /** Die letzten Benachrichtigungen, neueste zuerst. */
    val deliveries: Flow<List<Delivery>> = store.data.map { data ->
        data[DELIVERIES].orEmpty().map { Delivery(it.substringBefore('|').toLong(), it.substringAfter('|').toLong()) }.sortedByDescending { it.shown }
    }

    suspend fun addDelivery(planned: Long, shown: Long) {
        store.edit { data -> data[DELIVERIES] = (data[DELIVERIES].orEmpty() + "$planned|$shown").sortedByDescending { it.substringAfter('|').toLong() }.take(5).toSet() }
    }

    /** Der Text der nächsten Benachrichtigung, fertig nach dem Abruf. Er gilt nur, solange die Einstellungen dieselben sind. */
    suspend fun prepare(briefing: Briefing, onlyGoodNews: Boolean, hideResults: Boolean) {
        val lines = listOf("$onlyGoodNews|$hideResults", briefing.opens.id, briefing.title, briefing.goodNews.orEmpty()) + briefing.headlines
        store.edit { data -> data[PREPARED] = lines.joinToString("\n") { it.replace('\n', ' ') } }
    }

    suspend fun prepared(onlyGoodNews: Boolean, hideResults: Boolean): Briefing? {
        val lines = store.data.first()[PREPARED]?.split('\n')?.takeIf { it.size >= 4 && it[0] == "$onlyGoodNews|$hideResults" } ?: return null
        return Briefing(lines[2], lines.drop(4), lines[3].ifEmpty { null }, Section.of(lines[1]) ?: return null)
    }

    /** Ob die Erklärung zu den Erlaubnissen schon gezeigt wurde. */
    val welcomed: Flow<Boolean> = store.data.map { it[WELCOMED] ?: false }

    suspend fun setWelcomed() {
        store.edit { it[WELCOMED] = true }
    }

    private fun key(section: Section) = stringSetPreferencesKey("besucht_${section.id}")

    companion object {
        private val MORNING = booleanPreferencesKey("morgen_an")
        private val WEEKDAY = intPreferencesKey("morgen_werktag")
        private val WEEKEND = intPreferencesKey("morgen_wochenende")
        private val ONLY_GOOD = booleanPreferencesKey("morgen_nur_good_news")
        private val DELIVERIES = stringSetPreferencesKey("morgen_gezeigt")
        private val PREPARED = stringPreferencesKey("morgen_text")
        private val WELCOMED = booleanPreferencesKey("begruesst")
        private val HIDE_RESULTS = booleanPreferencesKey("ergebnisse_verbergen")

        fun fingerprint(id: String): String = id.hashCode().toString(36)
    }
}
