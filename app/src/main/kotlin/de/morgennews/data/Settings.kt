package de.morgennews.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import de.morgennews.core.Section
import kotlinx.coroutines.flow.Flow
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

    private fun key(section: Section) = stringSetPreferencesKey("besucht_${section.id}")

    companion object {
        private val HIDE_RESULTS = booleanPreferencesKey("ergebnisse_verbergen")

        fun fingerprint(id: String): String = id.hashCode().toString(36)
    }
}
