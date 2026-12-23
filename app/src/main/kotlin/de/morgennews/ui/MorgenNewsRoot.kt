package de.morgennews.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
    val welcomed by viewModel.welcomed.collectAsStateWithLifecycle()
    if (welcomed == false) return MorningSetup(onDone = viewModel::setWelcomed)
    var area by rememberSaveable { mutableStateOf(Area.NEWS) }
    BackHandler(enabled = area != Area.NEWS) { area = Area.NEWS }
    val requested by viewModel.requested.collectAsStateWithLifecycle()
    LaunchedEffect(requested) { if (requested != null) area = Area.NEWS }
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
            Crossfade(area, label = "Bereich") { shown -> holder.SaveableStateProvider(shown.name) { Column {
                when (shown) {
                    Area.NEWS -> NewsScreen(viewModel)
                    Area.SAVED -> {
                        val saved by viewModel.saved.collectAsStateWithLifecycle()
                        ScreenTitle("Gemerkt")
                        val covers by viewModel.savedCovers.collectAsStateWithLifecycle()
                        if (saved.isEmpty()) Hint("Noch nichts gemerkt", "Tippe bei einer Meldung auf das Lesezeichen, dann findest du sie hier wieder.")
                        else covers?.let { ArticleList(saved, it, accent = MaterialTheme.colorScheme.primary, rememberArticleActions(viewModel)) }
                    }
                    Area.SETTINGS -> SourceStatusScreen(viewModel)
                }
            } } }
        }
    }
}
