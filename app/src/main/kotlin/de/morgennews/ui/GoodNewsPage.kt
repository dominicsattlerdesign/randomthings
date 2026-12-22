package de.morgennews.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import de.morgennews.R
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
    val open = rememberArticleOpener()
    val list = rememberLazyListState()
    val shown = stories.filter { topic == null || it.lead.goodTopic == topic }.take(21)
    MarkSeen(list, shown.map { it.lead.id }, viewModel::markSeen)
    LazyColumn(
        Modifier.fillMaxSize().background(if (isSystemInDarkTheme()) Color(0xFF1A1E16) else Color(0xFFFEFEF6)),
        list, contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        item(key = "filter") { TopicChips(GoodTopic.entries, topic, { it.title }, Section.GOOD_NEWS.accent) { topic = it } }
        if (shown.isEmpty()) item(key = "leer") { Hint("Gerade nichts Neues", "Zu diesem Thema kommt bald wieder etwas Schönes.") }
        items(shown, key = { it.lead.id }) { story ->
            GoodNewsCard(story, articles, viewModel.translationCredit, open, viewModel::toggleSaved, viewModel::rejectGoodNews, Modifier.animateItem())
        }
    }
}

/** Großes Bild, viel Platz. Dieselbe Karte steht auf der Startseite als „Good News des Tages“. */
@Composable
fun GoodNewsCard(
    story: Story, articles: Map<String, Article>, credit: String?, onOpen: (Article) -> Unit, onToggleSaved: (Article) -> Unit, onReject: (Article) -> Unit, modifier: Modifier = Modifier,
) {
    val article = articles[story.lead.id] ?: return
    val accent = Section.GOOD_NEWS.accent
    var original by rememberSaveable(article.id, article.titleDe) { mutableStateOf(false) }
    Surface(modifier.fillMaxWidth().padding(horizontal = 16.dp), RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 2.dp) {
        Column(Modifier.clickable { onOpen(article) }) {
            article.imageUrl?.let {
                AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9).background(accent.copy(alpha = 0.16f)))
            }
            Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 10.dp)) {
                story.lead.goodTopic?.let { Text(it.title, style = MaterialTheme.typography.labelLarge, color = accent, fontWeight = FontWeight.Bold) }
                Text(
                    if (original) article.title else article.shownTitle, Modifier.padding(top = 6.dp, end = 8.dp),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                )
                (if (original) article.teaser else article.shownTeaser)?.let {
                    Text(it, Modifier.padding(top = 8.dp, end = 8.dp), maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                }
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${article.sourceName} · ${Formats.moment(article.published)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        article.imageCredit?.let { Text("Bild: $it", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (article.isTranslated) Text(listOfNotNull("Übersetzt", credit).joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { onToggleSaved(article) }) {
                        Icon(
                            painterResource(if (article.saved) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark),
                            contentDescription = if (article.saved) "Nicht mehr merken" else "Merken", tint = accent,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    if (article.isTranslated) TextLink(if (original) "Übersetzung zeigen" else "Original zeigen", accent) { original = !original }
                    TextLink("Das ist keine Good News", MaterialTheme.colorScheme.onSurfaceVariant) { onReject(article) }
                }
            }
        }
    }
}

/** „Alle“ und ein Filter je Thema. Der gewählte trägt zusätzlich zur Farbe einen Haken. */
@Composable
fun <T : Any> TopicChips(options: List<T>, selected: T?, label: (T) -> String, accent: Color, onSelect: (T?) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
fun TextLink(text: String, color: Color, onClick: () -> Unit) {
    Text(
        text, Modifier.clip(RoundedCornerShape(4.dp)).clickable(onClick = onClick).padding(vertical = 12.dp),
        style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.SemiBold,
    )
}
