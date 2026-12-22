package de.morgennews.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.morgennews.core.Section
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewsScreen(viewModel: NewsViewModel) {
    val sections = Section.entries
    val pager = rememberPagerState { sections.size }
    val scope = rememberCoroutineScope()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val accent = sections[pager.currentPage].accent

    Column(Modifier.fillMaxSize()) {
        PrimaryScrollableTabRow(
            selectedTabIndex = pager.currentPage,
            containerColor = MaterialTheme.colorScheme.background,
            edgePadding = 8.dp,
            indicator = {
                TabRowDefaults.PrimaryIndicator(
                    Modifier.tabIndicatorOffset(pager.currentPage, matchContentSize = true),
                    width = androidx.compose.ui.unit.Dp.Unspecified,
                    color = accent,
                )
            },
        ) {
            sections.forEachIndexed { index, section ->
                val selected = index == pager.currentPage
                Tab(
                    selected = selected,
                    onClick = { scope.launch { pager.animateScrollToPage(index) } },
                    selectedContentColor = accent,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    text = { Text(section.title, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
                )
            }
        }
        PullToRefreshBox(refreshing, onRefresh = viewModel::refresh, Modifier.fillMaxSize()) {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { sections[it].id }) { page ->
                val section = sections[page]
                if (section == Section.HEUTE) TodayPage(viewModel) else SectionPage(viewModel, section)
            }
        }
    }
}

@Composable
private fun SectionPage(viewModel: NewsViewModel, section: Section) {
    val articles by viewModel.section(section).collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val untranslated by viewModel.untranslated.collectAsStateWithLifecycle()
    val list = articles ?: return
    if (list.isEmpty()) {
        // In einer LazyColumn, damit das Herunterziehen auch auf der leeren Seite funktioniert.
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                CrashNotice()
                if (untranslated > 0) TranslationNotice(viewModel)
                else if (refreshing) Hint("Nachrichten werden geladen", "Beim ersten Mal dauert das einen Moment.")
                else Hint("Hier ist noch nichts", "Ziehe nach unten, um die Quellen abzurufen.")
            }
        }
    } else ArticleList(list, section.accent, viewModel.translationCredit, viewModel::toggleSaved)
}

/** Vorläufige Startseite: je Sparte die neueste Meldung. Auswahl und Aufbau folgen in Schritt 4 und 6. */
@Composable
private fun TodayPage(viewModel: NewsViewModel) {
    val lastUpdate by viewModel.lastUpdate.collectAsStateWithLifecycle()
    val offline by viewModel.offline.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val open = rememberArticleOpener()
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(Formats.today(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                val stand = lastUpdate?.let { "Stand: ${Formats.moment(it)}" }
                Text(
                    when {
                        offline -> "Keine Verbindung. " + (stand ?: "Noch keine Ausgabe gespeichert.")
                        stand != null -> stand
                        refreshing -> "Erste Ausgabe wird geladen …"
                        else -> "Noch keine Ausgabe. Ziehe nach unten zum Laden."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item(key = "absturz") { CrashNotice() }
        item(key = "uebersetzung") { TranslationNotice(viewModel) }
        for (section in Section.entries - Section.HEUTE - Section.VIDEOS) item(key = section.id) {
            val articles by viewModel.section(section).collectAsStateWithLifecycle()
            val article = articles?.firstOrNull { it.videoId == null } ?: return@item
            Column {
                Text(
                    section.title, Modifier.padding(start = 16.dp, top = 12.dp),
                    color = section.accent, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                )
                ArticleRow(article, section.accent, viewModel.translationCredit, open, viewModel::toggleSaved)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
