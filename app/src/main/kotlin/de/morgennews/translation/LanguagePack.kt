package de.morgennews.translation

import de.morgennews.core.TranslationEngine
import kotlinx.coroutines.flow.StateFlow

sealed interface PackState {
    /** Noch nicht geprüft, was auf dem Gerät liegt. */
    data object Unknown : PackState
    data object Missing : PackState
    /** Der Download beginnt, sobald WLAN da ist. */
    data class WaitingForWifi(val missingBytes: Long) : PackState
    data class Downloading(val doneBytes: Long, val totalBytes: Long) : PackState
    data object Ready : PackState
    data class Failed(val reason: String? = null) : PackState
    /** Dem Gerät fehlt ein Bestandteil, ohne den das Programm nicht läuft. */
    data object Unsupported : PackState
}

/** Das Übersetzungsprogramm läuft nicht. Das liegt nicht an der einzelnen Meldung, sie bleibt für später stehen. */
class TranslatorUnavailable(cause: Throwable) : Exception(cause)

/** Übersetzungsprogramm samt seinen Sprachpaketen. Wer den Übersetzer austauscht, liefert eine neue Fassung hiervon. */
interface LanguagePack : TranslationEngine {
    /** Name des Anbieters, falls er direkt an jeder übersetzten Meldung stehen muss. */
    val credit: String?

    /** Herkunft und Lizenz des Übersetzers, steht in den Einstellungen. */
    val legalNotice: String
    val state: StateFlow<PackState>

    /** Lädt fehlende Sprachpakete. Kehrt zurück, wenn alles da ist oder der Download gescheitert ist. */
    suspend fun prepare(languages: Set<String>, allowMobileData: Boolean)

    /** Der Nutzer will es nach einem Fehler ausdrücklich noch einmal versuchen. */
    fun retry() {}

    /** Gibt den Arbeitsspeicher der Sprachmodelle wieder frei. */
    fun release()
}
