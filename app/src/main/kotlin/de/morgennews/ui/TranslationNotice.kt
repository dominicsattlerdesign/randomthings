package de.morgennews.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.morgennews.MorgenNewsApp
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
        is PackState.Failed -> Notice(
            "Übersetzung klappt gerade nicht", (s.reason?.let { "$it " } ?: "") +
                "Neue fremdsprachige Meldungen erscheinen, sobald es wieder geht.",
            action = "Erneut versuchen" to viewModel::retryTranslation,
        )
        PackState.Ready -> if (pending > 0) Notice("Übersetzung läuft", if (pending == 1) "Noch 1 Meldung" else "Noch $pending Meldungen", loading = true)
        PackState.Unknown, PackState.Missing -> Unit
    }
}

/** Nach einem Absturz: Der Bericht liegt nur auf dem Gerät und lässt sich von Hand weitergeben. */
@Composable
fun CrashNotice() {
    val context = LocalContext.current
    val report = (context.applicationContext as? MorgenNewsApp)?.crashReport ?: return
    var text by remember { mutableStateOf(report.read()) }
    val shown = text ?: return
    Notice(
        "Die App ist zuletzt abgestürzt", "Der Bericht hilft bei der Fehlersuche. Er bleibt auf deinem Gerät, außer du teilst ihn selbst.",
        action = "Bericht teilen" to {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shown)
            context.startActivity(Intent.createChooser(send, "Bericht teilen"))
        },
        second = "Ausblenden" to { report.dismiss(); text = null },
    )
}

@Composable
private fun Notice(title: String, text: String, loading: Boolean = false, progress: Float? = null, action: Pair<String, () -> Unit>? = null, second: Pair<String, () -> Unit>? = null) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(text, style = MaterialTheme.typography.bodyMedium)
            val bar = Modifier.fillMaxWidth().padding(top = 4.dp)
            if (progress != null) LinearProgressIndicator({ progress }, bar) else if (loading) LinearProgressIndicator(bar)
            Row { listOfNotNull(action, second).forEach { (label, run) -> TextButton(onClick = run) { Text(label) } } }
        }
    }
}

private fun megabytes(bytes: Long) = (bytes + 500_000) / 1_000_000
