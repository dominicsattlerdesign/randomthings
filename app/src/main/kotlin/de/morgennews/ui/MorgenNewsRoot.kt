package de.morgennews.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.morgennews.R

private enum class Area(val label: String, val icon: Int) {
    NEWS("Nachrichten", R.drawable.ic_news),
    SAVED("Gemerkt", R.drawable.ic_bookmark),
    SETTINGS("Einstellungen", R.drawable.ic_settings),
}

@Composable
fun MorgenNewsRoot(viewModel: NewsViewModel) {
    var area by rememberSaveable { mutableStateOf(Area.NEWS) }
    val holder = rememberSaveableStateHolder()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                for (entry in Area.entries) NavigationBarItem(
                    selected = area == entry,
                    onClick = { area = entry },
                    icon = { Icon(painterResource(entry.icon), contentDescription = null) },
                    label = { Text(entry.label) },
                )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            holder.SaveableStateProvider(area.name) {
                when (area) {
                    Area.NEWS -> NewsScreen(viewModel)
                    Area.SAVED -> {
                        val saved by viewModel.saved.collectAsStateWithLifecycle()
                        ScreenTitle("Gemerkt")
                        if (saved.isEmpty()) Hint("Noch nichts gemerkt", "Tippe bei einer Meldung auf das Lesezeichen, dann findest du sie hier wieder.")
                        else ArticleList(saved, accent = MaterialTheme.colorScheme.primary, credit = viewModel.translationCredit, onToggleSaved = viewModel::toggleSaved)
                    }
                    Area.SETTINGS -> SourceStatusScreen(viewModel)
                }
            }
        }
    }
}
