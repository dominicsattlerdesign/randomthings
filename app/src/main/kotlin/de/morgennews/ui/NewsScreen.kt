package de.morgennews.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.morgennews.core.Section
import de.morgennews.core.Story
import de.morgennews.data.Article
import de.morgennews.data.ShownEdition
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
            RejectionNotice(viewModel, Modifier.align(Alignment.BottomCenter).zIndex(1f))
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { sections[it].id }) { page ->
                val section = sections[page]
                if (section == Section.HEUTE) TodayPage(viewModel) else SectionPage(viewModel, section)
            }
        }
    }
}

/** Bestätigt einen Einspruch in „Only Good News“ und bietet an, ihn zurückzunehmen. */
@Composable
private fun RejectionNotice(viewModel: NewsViewModel, modifier: Modifier) {
    val host = remember { SnackbarHostState() }
    val rejected by viewModel.rejected.collectAsStateWithLifecycle()
    LaunchedEffect(rejected) {
        val article = rejected ?: return@LaunchedEffect
        val answer = host.showSnackbar("Entfernt. Ähnliches prüfe ich ab jetzt strenger.", actionLabel = "Rückgängig", duration = SnackbarDuration.Long)
        viewModel.rejectionShown(article, takeBack = answer == SnackbarResult.ActionPerformed)
    }
    SnackbarHost(host, modifier)
}

@Composable
private fun SectionPage(viewModel: NewsViewModel, section: Section) {
    val edition by viewModel.edition.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val untranslated by viewModel.untranslated.collectAsStateWithLifecycle()
    val shown = edition ?: return
    val list = shown.edition.sections.getValue(section)
    if (list.isEmpty()) {
        // In einer LazyColumn, damit das Herunterziehen auch auf der leeren Seite funktioniert.
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                if (section != Section.GOOD_NEWS) CrashNotice()
                if (untranslated > 0) TranslationNotice(viewModel)
                else if (refreshing) Hint("Nachrichten werden geladen", "Beim ersten Mal dauert das einen Moment.")
                else Hint("Hier ist noch nichts", "Ziehe nach unten, um die Quellen abzurufen.")
            }
        }
    } else if (section == Section.GOOD_NEWS) GoodNewsPage(list, shown.articles, viewModel)
    else if (section == Section.TIEFGANG) DepthPage(list, shown.articles, viewModel)
    else StoryList(list, shown.articles, section.accent, viewModel.translationCredit, viewModel::toggleSaved)
}

/** Startseite mit fertiger Auswahl. Gestaltung, Lakers-Karte und „Alle anzeigen“ folgen in Schritt 6. */
@Composable
private fun TodayPage(viewModel: NewsViewModel) {
    val lastUpdate by viewModel.lastUpdate.collectAsStateWithLifecycle()
    val offline by viewModel.offline.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val open = rememberArticleOpener()
    val shown by viewModel.edition.collectAsStateWithLifecycle()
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
        val current = shown ?: return@LazyColumn
        val edition = current.edition
        stories("Das Wichtigste heute", null, edition.top, current, viewModel, open)
        for (section in Section.entries - Section.TIEFGANG - Section.GOOD_NEWS) stories(section.title, section, edition.today[section].orEmpty(), current, viewModel, open)
        stories("Zum Nachdenken", Section.TIEFGANG, edition.today[Section.TIEFGANG].orEmpty(), current, viewModel, open)
        edition.today[Section.GOOD_NEWS]?.firstOrNull()?.let { story ->
            item(key = "titel-goodnews") { SectionTitle("Good News des Tages", Section.GOOD_NEWS) }
            item(key = "goodnews-${story.lead.id}") {
                GoodNewsCard(story, current.articles, viewModel.translationCredit, open, viewModel::toggleSaved, viewModel::rejectGoodNews, Modifier.padding(vertical = 12.dp))
            }
        }
        if (edition.top.isNotEmpty()) item(key = "ende") { Hint("Das war’s für heute", "Mehr findest du in den Sparten.") }
    }
}

@Composable
private fun SectionTitle(title: String, section: Section) {
    Text(title, Modifier.padding(start = 16.dp, top = 20.dp), color = section.accent, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

private fun LazyListScope.stories(title: String, section: Section?, stories: List<Story>, shown: ShownEdition, viewModel: NewsViewModel, open: (Article) -> Unit) {
    if (stories.isEmpty()) return
    item(key = "titel-$title") { SectionTitle(title, section ?: Section.HEUTE) }
    items(stories, key = { "$title-${it.lead.id}" }) { story ->
        StoryRow(story, shown.articles, story.section.accent, viewModel.translationCredit, open, viewModel::toggleSaved, showSection = section == null)
    }
}
