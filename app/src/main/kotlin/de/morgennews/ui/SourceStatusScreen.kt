package de.morgennews.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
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
    val sorted = viewModel.sources.sortedWith(compareBy({ states[it.url]?.error == null }, { it.name.lowercase() }))
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ScreenTitle("Quellen")
            val working = viewModel.sources.count { states[it.url]?.let { s -> s.lastSuccess != null && s.error == null } == true }
            Text("$working von ${viewModel.sources.size} Quellen funktionieren", Modifier.padding(horizontal = 16.dp))
        }
        items(sorted, key = { it.url }) { source ->
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(source.name + if (source.isVideo) " (YouTube)" else "", fontWeight = FontWeight.SemiBold)
                Text(
                    source.sections.joinToString { it.title } + if (source.lean == Lean.KEINE) "" else " · ${source.lean.label}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(status(source, states[source.url]), style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
        item {
            ScreenTitle("Übersetzung")
            Text(
                "Fremdsprachige Meldungen übersetzt ein Programm von Google auf deinem Gerät. Die Texte verlassen es dabei nicht. " +
                    "Beim Laden der Sprachpakete und für Programmeinstellungen nimmt das Programm Verbindung zu Google auf.",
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
