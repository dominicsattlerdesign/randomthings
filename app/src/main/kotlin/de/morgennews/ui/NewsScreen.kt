package de.morgennews.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.morgennews.Pictures
import de.morgennews.R
import de.morgennews.core.GameResult
import de.morgennews.core.LakersGame
import de.morgennews.core.NbaGame
import de.morgennews.core.Section
import de.morgennews.core.SectionFilter
import de.morgennews.core.Story
import de.morgennews.data.Article
import de.morgennews.data.ShownEdition
import de.morgennews.data.pictures
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewsScreen(viewModel: NewsViewModel) {
    val plan = viewModel.sections.collectAsStateWithLifecycle().value ?: return
    val sections = plan.visible
    var last by rememberSaveable { mutableStateOf(Section.HEUTE.id) }
    // Nach einer Änderung der Reihenfolge meint dieselbe Seitenzahl eine andere Sparte.
    val pager = key(sections.joinToString { it.id }) { rememberPagerState(sections.indexOfFirst { it.id == last }.coerceAtLeast(0)) { sections.size } }
    LaunchedEffect(pager, pager.currentPage) { last = sections[pager.currentPage].id }
    val scope = rememberCoroutineScope()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val current = sections[pager.currentPage.coerceAtMost(sections.lastIndex)]
    val accent by animateColorAsState(current.accent, label = "Kennfarbe")
    val unseen by viewModel.unseen.collectAsStateWithLifecycle()
    val shown by viewModel.edition.collectAsStateWithLifecycle()
    val show: (Section) -> Unit = { scope.launch { pager.animateScrollToPage(sections.indexOf(it).coerceAtLeast(0)) } }
    BackHandler(enabled = pager.currentPage != 0) { show(Section.HEUTE) }
    LaunchedEffect(pager.settledPage, shown?.edition) {
        val edition = shown?.edition ?: return@LaunchedEffect
        delay(1_500)
        viewModel.markVisited(sections[pager.settledPage], edition)
    }
    PrefetchPictures(shown, viewModel)
    val votes by viewModel.votes.collectAsStateWithLifecycle()
    val requested by viewModel.requested.collectAsStateWithLifecycle()
    LaunchedEffect(requested, pager) {
        requested?.let { pager.scrollToPage(sections.indexOf(it).coerceAtLeast(0)); viewModel.opened() }
    }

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
                    onClick = { show(section) },
                    selectedContentColor = accent,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    text = {
                        // In „Only Good News“ soll nichts zu anderen Nachrichten locken, deshalb verschwinden die Punkte dort.
                        TabLabel(section.title, selected, if (section in unseen && !selected && current != Section.GOOD_NEWS) section.accent else null)
                    },
                )
            }
        }
        PullToRefreshBox(refreshing, onRefresh = viewModel::refresh, Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalHideResults provides (shown?.hideResults == true), LocalVotes provides votes) {
                HorizontalPager(pager, Modifier.fillMaxSize(), key = { sections[it].id }) { page ->
                    val section = sections[page]
                    if (section == Section.HEUTE) TodayPage(viewModel, sections, show) else SectionPage(viewModel, section)
                }
            }
        }
    }
}

@Composable
private fun TabLabel(title: String, selected: Boolean, dot: Color?) {
    Row(verticalAlignment = Alignment.Top) {
        Text(title, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
        Box(Modifier.padding(start = 3.dp).size(6.dp).background(dot ?: Color.Transparent, CircleShape).semantics { if (dot != null) contentDescription = "neue Meldungen" })
    }
}

/** Hebt die Bilder der Startseite und den Anfang jeder Sparte für später auf. */
@Composable
private fun PrefetchPictures(shown: ShownEdition?, viewModel: NewsViewModel) {
    val context = LocalContext.current
    val urls = remember(shown?.edition) {
        shown?.pictures()
    }
    val look by viewModel.look.collectAsStateWithLifecycle()
    LaunchedEffect(urls, look?.pictures) {
        delay(5_000)
        val mode = look?.pictures ?: return@LaunchedEffect
        urls?.let { Pictures.prefetch(context, it, mode) }
    }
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
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp)) {
            // Ergebnisse und Tabelle hängen nicht davon ab, ob es schon Meldungen gibt.
            if (section == Section.NBA) item(key = "nba-stand") { NbaStand(viewModel) }
            item {
                if (section != Section.GOOD_NEWS) CrashNotice()
                if (untranslated > 0) TranslationNotice(viewModel)
                else if (refreshing) Hint("Nachrichten werden geladen", "Beim ersten Mal dauert das einen Moment.")
                else Hint("Hier ist noch nichts", "Ziehe nach unten, um die Quellen abzurufen.")
            }
        }
    } else if (section == Section.GOOD_NEWS) GoodNewsPage(list, shown.articles, viewModel)
    else if (section == Section.TIEFGANG) DepthPage(list, shown.articles, viewModel)
    else FilteredPage(section, shown, viewModel)
}

@Composable
private fun NbaStand(viewModel: NewsViewModel) {
    val board by viewModel.nba.collectAsStateWithLifecycle()
    board?.let { NbaCard(it) }
}

/** Hauptmeldung groß, darunter bis zu 20 weitere, je nach Sparte mit Filtern. */
@Composable
private fun FilteredPage(section: Section, shown: ShownEdition, viewModel: NewsViewModel) {
    var filter by rememberSaveable { mutableStateOf<SectionFilter?>(null) }
    val actions = rememberArticleActions(viewModel)
    val list = rememberLazyListState()
    val accent = section.accent
    val filters = remember(section) { SectionFilter.of(section) }
    val stories = filter?.let { shown.edition.filtered[it].orEmpty() } ?: shown.edition.sections.getValue(section)
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "filter") { if (filters.isNotEmpty()) TopicChips(filters, filter, { it.title }, accent) { filter = it } }
        if (section == Section.NBA && (filter == null || filter == SectionFilter.ERGEBNISSE)) item(key = "nba-stand") { NbaStand(viewModel) }
        if (stories.isEmpty()) item(key = "leer") { Hint("Dazu gibt es gerade nichts", "Unter „Alle“ findest du die übrigen Meldungen.") }
        itemsIndexed(stories, key = { _, story -> story.lead.id }) { index, story ->
            PaperCard(Modifier.animateItem()) { StoryView(story, shown.articles, accent, actions, if (index == 0) ArticleSize.LARGE else ArticleSize.LIST) }
        }
    }
}

/** Startseite: in etwa drei Minuten durchgelesen, mit einem klaren Ende. */
@Composable
private fun TodayPage(viewModel: NewsViewModel, sections: List<Section>, onShowAll: (Section) -> Unit) {
    val shown by viewModel.edition.collectAsStateWithLifecycle()
    val actions = rememberArticleActions(viewModel)
    val nba by viewModel.nba.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "kopf") { TodayHeader(viewModel) }
        item(key = "wetter") { WeatherCard(viewModel) }
        item(key = "absturz") { CrashNotice() }
        item(key = "uebersetzung") { TranslationNotice(viewModel) }
        val current = shown ?: return@LazyColumn
        val edition = current.edition
        val articles = current.articles
        edition.top.firstOrNull()?.let { first ->
            item(key = "titel-top") { SectionTitle("Das Wichtigste heute", Section.HEUTE.accent) }
            item(key = "top") { PaperCard { StoryView(first, articles, first.section.accent, actions, ArticleSize.LARGE, showSection = true) } }
        }
        if (edition.top.size > 1) item(key = "weitere") { StoryBlock(edition.top.drop(1), articles, actions, Modifier.padding(top = 12.dp), showSection = true) }
        // Steht im Spielplan schon ein neueres Spiel als im jüngsten Video, zählt der Spielplan.
        val latest = nba?.lastLakersGame?.takeIf { Section.NBA in sections && System.currentTimeMillis() - it.start < 5 * 24 * 3_600_000L }
        val game = edition.lakersGame?.takeIf { latest == null || !latest.day.isAfter(it.match.date) }
        if (edition.lakers.isNotEmpty() || game != null || latest != null) {
            item(key = "titel-lakers") { SectionTitle("Lakers", Section.NBA.accent, mark = LakersGold) }
            item(key = "lakers") { 
                // Das Video zum letzten Spiel steht schon oben auf der Karte.
                val stories = edition.lakers.map { if (it.video?.id == game?.recap?.id) it.copy(video = null) else it }
                StoryBlock(stories, articles, actions, line = LakersGold) { if (game != null) LastGame(game, game.result ?: nba?.resultOf(game.match), actions) else latest?.let { LastScore(it) } }
            }
        }
        for (section in sections - Section.TIEFGANG - Section.GOOD_NEWS) {
            val stories = edition.today[section].orEmpty()
            if (stories.isEmpty()) continue
            item(key = "titel-${section.id}") { SectionTitle(section.title, section.accent) { onShowAll(section) } }
            item(key = section.id) { StoryBlock(stories, articles, actions) }
        }
        edition.today[Section.TIEFGANG]?.firstOrNull()?.let { story ->
            item(key = "titel-tiefgang") { SectionTitle("Zum Nachdenken", Section.TIEFGANG.accent) { onShowAll(Section.TIEFGANG) } }
            item(key = "tiefgang") { PaperCard { StoryView(story, articles, story.section.accent, actions) } }
        }
        edition.today[Section.GOOD_NEWS]?.firstOrNull()?.let { story ->
            item(key = "titel-goodnews") { SectionTitle("Good News des Tages", Section.GOOD_NEWS.accent) { onShowAll(Section.GOOD_NEWS) } }
            item(key = "goodnews") { GoodNewsCard(story, articles, actions, viewModel::rejectGoodNews) }
        }
        if (edition.top.isNotEmpty()) item(key = "ende") { TheEnd() }
    }
}

@Composable
private fun TodayHeader(viewModel: NewsViewModel) {
    val lastUpdate by viewModel.lastUpdate.collectAsStateWithLifecycle()
    val offline by viewModel.offline.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)) {
        Text(Formats.today(), style = MaterialTheme.typography.headlineMedium)
        val stand = lastUpdate?.let { "Stand: ${Formats.moment(it)}" }
        if (offline) Surface(Modifier.fillMaxWidth().padding(top = 8.dp), RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
            Column(Modifier.padding(12.dp)) {
                Text("Keine Verbindung", fontWeight = FontWeight.SemiBold)
                Text(lastUpdate?.let { "Du liest die letzte Ausgabe. Sie ist ${Formats.age(it)} alt (${Formats.moment(it)})." } ?: "Noch keine Ausgabe gespeichert.", style = MaterialTheme.typography.bodyMedium)
            }
        } else Text(
            stand ?: if (refreshing) "Erste Ausgabe wird geladen …" else "Noch keine Ausgabe. Ziehe nach unten zum Laden.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Letztes Spiel der Lakers. Den Endstand nennt ein eindeutiger Bericht, sonst der Spielplan. */
@Composable
private fun LastGame(game: LakersGame, result: GameResult?, actions: ArticleActions) {
    val hide = LocalHideResults.current
    var revealed by rememberSaveable(game.recap.id, hide) { mutableStateOf(false) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        Text("Letztes Spiel · ${Formats.gameDay(game.recap.published)}", style = MaterialTheme.typography.labelMedium, color = Section.NBA.accent, fontWeight = FontWeight.Bold)
        Text(game.match.pairing, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium)
        result?.takeIf { !hide || revealed }?.let {
            Text("${it.winner} gewinnen ${it.points}", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge)
            Text("Laut ${it.source}", style = MaterialTheme.typography.labelSmall, color = quiet)
        }
        FlowRow(Modifier.offset(x = (-4).dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextLink("Zusammenfassung ansehen", Section.NBA.accent) { actions.openVideo(game.recap) }
            TextLink("Bei YouTube suchen", Section.NBA.accent) { actions.searchVideo(game.match.search) }
            if (result != null && hide && !revealed) TextLink("Ergebnis zeigen", Section.NBA.accent) { revealed = true }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** Dasselbe, solange es zum letzten Spiel noch kein Video gibt. */
@Composable
private fun LastScore(game: NbaGame) {
    val hide = LocalHideResults.current
    var revealed by rememberSaveable(game.start, hide) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        Text("Letztes Spiel · ${Formats.gameDay(game.start)}", style = MaterialTheme.typography.labelMedium, color = Section.NBA.accent, fontWeight = FontWeight.Bold)
        Text("${game.away} bei den ${game.home}", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium)
        if (hide && !revealed) TextLink("Ergebnis zeigen", Section.NBA.accent, Modifier.offset(x = (-4).dp)) { revealed = true }
        else game.result?.let {
            Text("${it.winner} gewinnen ${it.points}", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge)
            Text("Laut ${it.source}", Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** Mehrere knappe Meldungen auf einer Karte. Nur die erste hat einen Anriss, damit die Startseite in etwa drei Minuten gelesen ist. */
@Composable
private fun StoryBlock(stories: List<Story>, articles: Map<String, Article>, actions: ArticleActions, modifier: Modifier = Modifier, showSection: Boolean = false, line: Color? = null, header: (@Composable () -> Unit)? = null) {
    PaperCard(modifier) {
        Column {
            line?.let { Box(Modifier.fillMaxWidth().height(4.dp).background(it)) }
            header?.invoke()
            stories.forEachIndexed { index, story ->
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                key(story.lead.id) { StoryView(story, articles, story.section.accent, actions, if (index == 0) ArticleSize.COMPACT else ArticleSize.HEADLINE, showSection) }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, accent: Color, mark: Color = accent, onShowAll: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 4.dp, height = 22.dp).background(mark, RoundedCornerShape(2.dp)))
        Text(title, Modifier.weight(1f).padding(start = 10.dp).semantics { heading() }, color = accent, style = MaterialTheme.typography.titleLarge)
        onShowAll?.let { TextButton(onClick = it, Modifier.semantics { contentDescription = "Alle anzeigen: $title" }) { Text("Alle anzeigen", color = accent) } }
    }
}

@Composable
private fun TheEnd() {
    Column(Modifier.fillMaxWidth().padding(top = 40.dp, bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(painterResource(R.drawable.ic_sunrise), contentDescription = null, Modifier.size(40.dp), tint = Section.HEUTE.accent)
        Text("Das war’s für heute", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleLarge)
        Text("Hab einen guten Tag.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
