package de.morgennews.translation

import de.morgennews.core.TranslationEngine
import kotlinx.coroutines.flow.StateFlow

sealed interface PackState {
    /** Noch nicht geprüft, was auf dem Gerät liegt. */
    data object Unknown : PackState
    data object Missing : PackState
    /** Der Download beginnt, sobald WLAN da ist. */
    data class WaitingForWifi(val done: Int, val total: Int) : PackState
    data class Downloading(val done: Int, val total: Int) : PackState
    data object Ready : PackState
    data object Failed : PackState
}

/** Übersetzungsprogramm samt seinen Sprachpaketen. Wer den Übersetzer austauscht, liefert eine neue Fassung hiervon. */
interface LanguagePack : TranslationEngine {
    /** Steht laut Vorgabe des Anbieters direkt an jeder übersetzten Meldung. */
    val credit: String

    /** Pflichthinweis des Anbieters, steht in den Einstellungen. */
    val legalNotice: String
    val state: StateFlow<PackState>

    /** Lädt fehlende Sprachpakete. Kehrt zurück, wenn alles da ist oder der Download gescheitert ist. */
    suspend fun prepare(languages: Set<String>, allowMobileData: Boolean)

    /** Erkennt die Sprache eigener Feeds; `null`, wenn sie unklar ist. */
    suspend fun detectLanguage(text: String): String?

    /** Gibt den Arbeitsspeicher der Sprachmodelle wieder frei. */
    fun release()
}
