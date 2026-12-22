package de.morgennews.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.morgennews.translation.PackState

/** Erklärt, warum fremdsprachige Meldungen noch fehlen. Verschwindet, sobald alles übersetzt ist. */
@Composable
fun TranslationNotice(viewModel: NewsViewModel) {
    val state by viewModel.languagePack.collectAsStateWithLifecycle()
    val pending by viewModel.untranslated.collectAsStateWithLifecycle()
    when (val s = state) {
        is PackState.WaitingForWifi -> Notice(
            "Sprachpakete fehlen noch",
            "Für die Übersetzung lädt die App einmalig rund ${(s.total - s.done) * PACK_MB} MB, sobald WLAN da ist. " +
                "Danach übersetzt sie direkt auf dem Gerät. Bis dahin siehst du nur deutsche Meldungen.",
            action = "Jetzt über Mobilfunk laden" to viewModel::loadLanguagesOverMobileData,
        )
        is PackState.Downloading -> Notice(
            "Sprachpaket ${s.done + 1} von ${s.total} wird geladen",
            "Das passiert nur einmal. Danach übersetzt die App direkt auf dem Gerät.", loading = true,
        )
        PackState.Failed -> Notice(
            "Sprachpakete konnten nicht geladen werden", "Bis dahin siehst du nur deutsche Meldungen.",
            action = "Erneut versuchen" to viewModel::translate,
        )
        PackState.Ready -> if (pending > 0) Notice("Übersetzung läuft", if (pending == 1) "Noch 1 Meldung" else "Noch $pending Meldungen", loading = true)
        PackState.Unknown, PackState.Missing -> Unit
    }
}

@Composable
private fun Notice(title: String, text: String, loading: Boolean = false, action: Pair<String, () -> Unit>? = null) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
            action?.let { (label, run) -> TextButton(onClick = run) { Text(label) } }
        }
    }
}

private const val PACK_MB = 36
