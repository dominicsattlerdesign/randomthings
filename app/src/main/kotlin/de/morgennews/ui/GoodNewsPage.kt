package de.morgennews.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.morgennews.core.GoodTopic
import de.morgennews.core.Section
import de.morgennews.core.Story
import de.morgennews.data.Article
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Der geschützte Ort: nur geprüfte gute Meldungen. Hier stehen bewusst keine Zähler, Störungen oder Verweise auf andere Nachrichten. */
@Composable
fun GoodNewsPage(stories: List<Story>, articles: Map<String, Article>, viewModel: NewsViewModel) {
    var topic by rememberSaveable { mutableStateOf<GoodTopic?>(null) }
    val actions = rememberArticleActions(viewModel)
    val list = rememberLazyListState()
    val shown = stories.filter { topic == null || it.lead.goodTopic == topic }.take(21)
    MarkSeen(list, shown.map { it.lead.id }, viewModel::markSeen)
    LazyColumn(
        Modifier.fillMaxSize().background(if (isSystemInDarkTheme()) goodNewsBackground.second else goodNewsBackground.first),
        list, contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item(key = "filter") { TopicChips(GoodTopic.entries, topic, { it.title }, Section.GOOD_NEWS.accent) { topic = it } }
        if (shown.isEmpty()) item(key = "leer") { Hint("Gerade nichts Neues", "Zu diesem Thema kommt bald wieder etwas Schönes.") }
        items(shown, key = { it.lead.id }) { GoodNewsCard(it, articles, actions, viewModel::rejectGoodNews, Modifier.animateItem()) }
    }
}

/** Großes Bild, viel Platz. Dieselbe Karte steht auf der Startseite als „Good News des Tages“. */
@Composable
fun GoodNewsCard(story: Story, articles: Map<String, Article>, actions: ArticleActions, onReject: (Article) -> Unit, modifier: Modifier = Modifier) {
    val article = articles[story.lead.id] ?: return
    val accent = Section.GOOD_NEWS.accent
    PaperCard(modifier) {
        Column {
            ArticleView(article, accent, actions, ArticleSize.LARGE, listOfNotNull(story.lead.goodTopic?.title))
            TextLink("Das ist keine Good News", MaterialTheme.colorScheme.onSurfaceVariant, Modifier.padding(start = 12.dp, bottom = 6.dp)) { onReject(article) }
        }
    }
}

/** „Alle“ und ein Filter je Thema. Der gewählte trägt zusätzlich zur Farbe einen Haken. */
@Composable
fun <T : Any> TopicChips(options: List<T>, selected: T?, label: (T) -> String, accent: Color, onSelect: (T?) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (option in listOf(null) + options) FilterChip(
            selected = option == selected, onClick = { onSelect(option) }, label = { Text(option?.let(label) ?: "Alle") },
            leadingIcon = if (option == selected) ({ Text("✓") }) else null,
            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.18f)),
        )
    }
}

/** Merkt sich, was wirklich auf dem Bildschirm stand. Kurzes Vorbeiwischen zählt nicht. */
@Composable
fun MarkSeen(list: LazyListState, ids: List<String>, onSeen: (Set<String>) -> Unit) {
    LaunchedEffect(list, ids) {
        val known = ids.toSet()
        snapshotFlow { list.layoutInfo.visibleItemsInfo.mapNotNullTo(HashSet()) { it.key as? String } }.collectLatest { visible ->
            delay(1_500)
            (visible intersect known).takeIf { it.isNotEmpty() }?.let(onSeen)
        }
    }
}

@Composable
fun TextLink(text: String, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text, modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 14.dp),
        style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.SemiBold,
    )
}
