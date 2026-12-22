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
            "Für die Übersetzung lädt die App einmalig rund ${megabytes(s.missingBytes)} MB, sobald WLAN da ist. " +
                "Danach übersetzt sie direkt auf dem Gerät. Bis dahin siehst du nur deutsche Meldungen.",
            action = "Jetzt über Mobilfunk laden" to viewModel::loadLanguagesOverMobileData,
        )
        is PackState.Downloading -> Notice(
            "Sprachpakete werden geladen",
            "${megabytes(s.doneBytes)} von ${megabytes(s.totalBytes)} MB. Das passiert nur einmal. Danach übersetzt die App direkt auf dem Gerät.",
            loading = true, progress = s.doneBytes.toFloat() / s.totalBytes,
        )
        PackState.Unsupported -> Notice(
            "Übersetzung nicht möglich",
            "Aktualisiere im Play Store die App „Android System WebView“. Bis dahin siehst du nur deutsche Meldungen.",
            action = "Erneut versuchen" to viewModel::translate,
        )
        PackState.Failed -> Notice(
            "Übersetzung klappt gerade nicht", "Vielleicht fehlt die Verbindung zum Laden der Sprachpakete. Neue fremdsprachige Meldungen erscheinen, sobald es wieder geht.",
            action = "Erneut versuchen" to viewModel::translate,
        )
        PackState.Ready -> if (pending > 0) Notice("Übersetzung läuft", if (pending == 1) "Noch 1 Meldung" else "Noch $pending Meldungen", loading = true)
        PackState.Unknown, PackState.Missing -> Unit
    }
}

@Composable
private fun Notice(title: String, text: String, loading: Boolean = false, progress: Float? = null, action: Pair<String, () -> Unit>? = null) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(text, style = MaterialTheme.typography.bodyMedium)
            val bar = Modifier.fillMaxWidth().padding(top = 4.dp)
            if (progress != null) LinearProgressIndicator({ progress }, bar) else if (loading) LinearProgressIndicator(bar)
            action?.let { (label, run) -> TextButton(onClick = run) { Text(label) } }
        }
    }
}

private fun megabytes(bytes: Long) = (bytes + 500_000) / 1_000_000
