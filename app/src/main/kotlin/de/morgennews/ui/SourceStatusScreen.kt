package de.morgennews.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.morgennews.core.Lean
import de.morgennews.core.Source
import de.morgennews.data.FeedState

/** Zeigt pro Quelle, ob sie funktioniert. Gestörte Quellen stehen oben. */
@Composable
fun SourceStatusScreen(viewModel: NewsViewModel) {
    val states by viewModel.feedStates.collectAsStateWithLifecycle()
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val own by viewModel.ownSources.collectAsStateWithLifecycle()
    val voices by viewModel.voices.collectAsStateWithLifecycle()
    val hideResults by viewModel.hideResults.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    if (adding) AddSourceDialog(viewModel) { adding = false }
    val sorted = sources.sortedWith(compareBy({ states[it.url]?.error == null }, { it.name.lowercase() }))
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ScreenTitle("Sport")
            Row(Modifier.fillMaxWidth().toggleable(hideResults, role = Role.Switch, onValueChange = viewModel::setHideResults).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 16.dp)) {
                    Text("Ergebnisse verbergen", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Verdeckt bei NBA und Fußball Spielstände, verräterische Überschriften und Bilder, bis du sie antippst. So kannst du Zusammenfassungen ansehen, ohne das Ergebnis zu kennen.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(hideResults, onCheckedChange = null)
            }
        }
        item {
            ScreenTitle("Quellen")
            val working = sources.count { states[it.url]?.let { s -> s.lastSuccess != null && s.error == null } == true }
            Text("$working von ${sources.size} Quellen funktionieren", Modifier.padding(horizontal = 16.dp))
            TextButton(onClick = { adding = true }, Modifier.padding(horizontal = 4.dp)) { Text("Quelle für „Tiefgang“ hinzufügen") }
        }
        if (voices.isNotEmpty()) item { ScreenTitle("Deine Stimmen in „Tiefgang“") }
        items(voices, key = { it.id }) { voice ->
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(voice.id.substringAfter(':'), fontWeight = FontWeight.SemiBold)
                    Text(if (voice.muted) "Stummgeschaltet" else "Du folgst", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { viewModel.chooseVoice(voice.id, null) }) { Text("Aufheben") }
            }
        }
        if (voices.isNotEmpty()) item { ScreenTitle("Alle Quellen") }
        items(sorted, key = { it.url }) { source ->
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(source.name + if (source.isVideo) " (YouTube)" else "", fontWeight = FontWeight.SemiBold)
                Text(
                    source.sections.joinToString { it.title } + if (source.lean == Lean.KEINE) "" else " · ${source.lean.label}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(status(source, states[source.url]), style = MaterialTheme.typography.bodySmall)
                if (own.any { it.url == source.url }) TextButton(onClick = { viewModel.removeSource(source.url) }, contentPadding = PaddingValues(0.dp)) { Text("Eigene Quelle entfernen") }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
        item {
            ScreenTitle("Übersetzung")
            Text(
                "Fremdsprachige Meldungen übersetzt ein Programm von Mozilla auf deinem Gerät. Es hat keinen Zugriff auf das Internet. " +
                    "Nur die Sprachpakete werden einmalig heruntergeladen.",
                Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                viewModel.translationNotice, Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun status(source: Source, state: FeedState?): String {
    val success = state?.lastSuccess?.let(Formats::moment)
    return when {
        state == null -> "Noch nicht abgerufen"
        state.error != null -> "Gestört: ${state.error}" + when {
            success != null -> " · zuletzt erfolgreich $success"
            !source.confirmed -> " · Adresse war noch nie bestätigt"
            else -> ""
        }
        else -> "Funktioniert · $success · ${state.itemCount} Einträge"
    }
}
