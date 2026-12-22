package de.morgennews.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import de.morgennews.R
import de.morgennews.core.Lean
import de.morgennews.core.Section
import de.morgennews.core.Story
import de.morgennews.data.Article

/** Artikel im Custom Tab öffnen, Videos direkt in der YouTube-App oder im Browser. */
@Composable
fun rememberArticleOpener(): (Article) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { article ->
            try {
                if (article.videoId != null) context.startActivity(Intent(Intent.ACTION_VIEW, article.link.toUri()))
                else CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, article.link.toUri())
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, "Auf dem Gerät ist kein Browser installiert", Toast.LENGTH_LONG).show()
            }
        }
    }
}

@Composable
fun ArticleList(articles: List<Article>, accent: Color, credit: String?, onToggleSaved: (Article) -> Unit) {
    val open = rememberArticleOpener()
    LazyColumn(Modifier.fillMaxSize()) {
        items(articles, key = { it.id }) { article ->
            ArticleRow(article, accent, credit, open, onToggleSaved)
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
fun StoryList(stories: List<Story>, articles: Map<String, Article>, accent: Color, credit: String?, onToggleSaved: (Article) -> Unit) {
    val open = rememberArticleOpener()
    LazyColumn(Modifier.fillMaxSize()) {
        items(stories, key = { it.lead.id }) { StoryRow(it, articles, accent, credit, open, onToggleSaved) }
    }
}

/** Eine Meldung aus der Rangliste mit den weiteren Quellen zum selben Ereignis. */
@Composable
fun StoryRow(
    story: Story, articles: Map<String, Article>, accent: Color, credit: String?,
    onOpen: (Article) -> Unit, onToggleSaved: (Article) -> Unit, showSection: Boolean = false,
) {
    val article = articles[story.lead.id] ?: return
    var why by rememberSaveable(story.lead.id) { mutableStateOf(false) }
    var views by rememberSaveable(story.lead.id) { mutableStateOf(false) }
    Column {
        ArticleRow(article, accent, credit, onOpen, onToggleSaved, listOfNotNull(if (showSection) story.section.title else null, if (story.focus != null) "Mein Schwerpunkt" else null))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            if (story.others.isNotEmpty()) TextLink(if (views) "Weniger" else "Andere Blickwinkel (${story.others.size})", accent) { views = !views }
            // In „Only Good News“ entscheidet der Filter, dort gibt es nichts zu erklären.
            if (story.section != Section.GOOD_NEWS && story.section != Section.VIDEOS) TextLink("Warum sehe ich das?", accent) { why = !why }
        }
        if (views) for (other in story.others) Column(Modifier.fillMaxWidth().clickable { articles[other.id]?.let(onOpen) }.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(other.source + if (other.lean == Lean.KEINE) "" else " · ${other.lean.label}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(other.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
        if (why) Text(story.why(), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun TextLink(text: String, accent: Color, onClick: () -> Unit) {
    Text(
        text, Modifier.clip(RoundedCornerShape(4.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.SemiBold,
    )
}

@Composable
fun ArticleRow(
    article: Article, accent: Color, credit: String?, onOpen: (Article) -> Unit, onToggleSaved: (Article) -> Unit, marks: List<String> = emptyList(),
) {
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(article) }.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            (marks + listOfNotNull(if (article.isOpinion) "Meinung" else null)).takeIf { it.isNotEmpty() }?.let {
                Text(it.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.Bold)
            }
            // Neue Fassung, neuer Zustand: Nach einem Textwechsel steht wieder die Übersetzung da.
            var original by rememberSaveable(article.id, article.titleDe) { mutableStateOf(false) }
            Text(if (original) article.title else article.shownTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            (if (original) article.teaser else article.shownTeaser)?.let {
                Text(
                    it, Modifier.padding(top = 4.dp), maxLines = 3, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        listOfNotNull(if (article.videoId != null) "Video" else null, article.sourceName, Formats.moment(article.published)).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (article.isTranslated) {
                        Text(listOfNotNull("Übersetzt", credit).joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            if (original) "Übersetzung zeigen" else "Original zeigen",
                            Modifier.clip(RoundedCornerShape(4.dp)).clickable { original = !original }.padding(vertical = 8.dp),
                            style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                IconButton(onClick = { onToggleSaved(article) }) {
                    Icon(
                        painterResource(if (article.saved) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark),
                        contentDescription = if (article.saved) "Nicht mehr merken" else "Merken",
                        tint = if (article.saved) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        article.imageUrl?.let {
            AsyncImage(
                it, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.padding(end = 8.dp).size(88.dp).clip(RoundedCornerShape(8.dp)).background(accent.copy(alpha = 0.12f)),
            )
        }
    }
}

@Composable
fun ScreenTitle(text: String) {
    Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
}

@Composable
fun Hint(title: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
