package de.morgennews.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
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
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import de.morgennews.R
import de.morgennews.core.Cover
import de.morgennews.core.Lean
import de.morgennews.core.Matches
import de.morgennews.core.NewsItem
import de.morgennews.core.Section
import de.morgennews.core.Spoilers
import de.morgennews.core.Story
import de.morgennews.data.Article

/** Was sich mit jeder Meldung tun lässt. */
class ArticleActions(private val context: Context, private val read: (Article) -> Unit, val credit: String?, val toggleSaved: (Article) -> Unit, val vote: (Article, Section, Boolean) -> Unit) {
    /** Artikel in der App lesen, Videos direkt in der YouTube-App oder im Browser öffnen. */
    fun open(article: Article) {
        if (article.videoId == null) read(article) else start { context.startActivity(Intent(Intent.ACTION_VIEW, article.link.toUri())) }
    }

    /** Die Seite der Quelle im Custom Tab. */
    fun openOriginal(article: Article) = start { CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, article.link.toUri()) }

    fun openVideo(video: NewsItem) = start { context.startActivity(Intent(Intent.ACTION_VIEW, video.link.toUri())) }

    /** Hilft, wenn ein Sportvideo in Deutschland gesperrt ist. */
    fun searchVideo(query: String) = start {
        context.startActivity(Intent(Intent.ACTION_VIEW, "https://www.youtube.com/results".toUri().buildUpon().appendQueryParameter("search_query", query).build()))
    }

    fun share(article: Article) = start {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, article.shownTitle).putExtra(Intent.EXTRA_TEXT, "${article.shownTitle}\n${article.link}")
        context.startActivity(Intent.createChooser(send, "Meldung teilen"))
    }

    private fun start(launch: () -> Unit) = try {
        launch()
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "Auf dem Gerät ist keine passende App installiert", Toast.LENGTH_LONG).show()
    }
}

@Composable
fun rememberArticleActions(viewModel: NewsViewModel): ArticleActions {
    val context = LocalContext.current
    return remember(context, viewModel) { ArticleActions(context, viewModel::read, viewModel.translationCredit, viewModel::toggleSaved, viewModel::vote) }
}

/** Hauptmeldung, Meldung auf einer Spartenseite, knappe Zeile auf der Startseite mit und ohne Anriss. */
enum class ArticleSize { LARGE, LIST, COMPACT, HEADLINE }

/** Helle Karte auf ruhigem Grund. */
@Composable
fun PaperCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier.fillMaxWidth().padding(horizontal = 12.dp), RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 1.dp, content = content)
}

@Composable
fun ArticleList(articles: List<Article>, covers: Map<String, Cover>, accent: Color, actions: ArticleActions) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(articles, key = { it.id }) { 
            var revealed by rememberSaveable(it.id) { mutableStateOf(false) }
            PaperCard(Modifier.animateItem()) { ArticleView(it, accent, actions, cover = covers[it.id].takeUnless { revealed }, onReveal = { revealed = true }) }
        }
    }
}

/** Ob „Ergebnisse verbergen“ eingeschaltet ist. */
val LocalHideResults = compositionLocalOf { false }

/** „Mehr davon“ (`true`) und „Weniger davon“ (`false`) je Meldung. */
val LocalVotes = compositionLocalOf { emptyMap<String, Boolean>() }

/** Ob Bilder geladen werden, nur aus dem Speicher kommen (Mobilfunk bei „Nur im WLAN“) oder ganz wegbleiben. */
enum class PictureAccess { LOAD, STORED, NONE }
val LocalPictures = compositionLocalOf { PictureAccess.LOAD }

/** Eine Meldung aus der Rangliste mit den weiteren Quellen zum selben Ereignis und dem passenden Spielvideo. */
@Composable
fun StoryView(story: Story, articles: Map<String, Article>, accent: Color, actions: ArticleActions, size: ArticleSize = ArticleSize.LIST, showSection: Boolean = false, onSourceInfo: ((NewsItem) -> Unit)? = null) {
    val article = articles[story.lead.id] ?: return
    val hide = LocalHideResults.current
    var why by rememberSaveable(story.lead.id) { mutableStateOf(false) }
    var views by rememberSaveable(story.lead.id) { mutableStateOf(false) }
    var revealed by rememberSaveable(story.lead.id, hide) { mutableStateOf(false) }
    val cover = remember(story, hide, revealed) { if (hide && !revealed) Spoilers.cover(story.lead) else null }
    val marks = listOfNotNull(if (showSection) story.section.title else null, if (story.focus != null) "Mein Schwerpunkt" else null, story.keyword?.let { "Schlüsselwort" }, if (story.video != null) "Video" else null) +
        if (story.section == Section.TIEFGANG) depthMarks(story.lead) else emptyList()
    val vote = LocalVotes.current[story.lead.id]
    val menu = buildList {
        if (story.section != Section.VIDEOS && story.section != Section.GOOD_NEWS) for ((label, more) in listOf("Mehr davon" to true, "Weniger davon" to false))
            add((if (vote == more) "✓ $label" else label) to { actions.vote(article, story.section, more) })
        onSourceInfo?.let { add("Quelle und Haltung" to { it(story.lead) }) }
        if (story.section != Section.VIDEOS && story.section != Section.GOOD_NEWS) add((if (why) "Begründung ausblenden" else "Warum sehe ich das?") to { why = !why })
    }
    Column(Modifier.animateContentSize()) {
        ArticleView(article, accent, actions, size, marks, menu, cover, onReveal = { revealed = true })
        if (why) Text(story.why(), Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val video = story.video
        val sportVideo = video ?: story.lead.takeIf { it.isVideo && Spoilers.SPORTS.any(it.sections::contains) }
        if (sportVideo != null && (video != null || size == ArticleSize.LARGE || size == ArticleSize.LIST)) FlowRow(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (video != null) TextLink("Zusammenfassung ansehen", accent) { actions.openVideo(video) }
            TextLink("Bei YouTube suchen", accent) { actions.searchVideo(Matches.of(sportVideo)?.search ?: "${sportVideo.source} ${sportVideo.originalTitle}") }
        }
        if (story.others.isNotEmpty()) {
            val label = if (story.lead.isVideo) "Weitere Videos zum Spiel" else "Andere Blickwinkel"
            TextLink(if (views) "Weniger" else "$label (${story.others.size})", accent, Modifier.padding(start = 12.dp, bottom = 4.dp)) { views = !views }
            if (views) for (other in story.others) {
                val covered = if (hide && !revealed) Spoilers.cover(other) else null
                Column(
                    Modifier.fillMaxWidth().clickable { if (covered == null || covered.opensDirectly) articles[other.id]?.let(actions::open) else revealed = true }.padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(other.source + if (other.lean == Lean.KEINE) "" else " · ${other.lean.label}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(covered?.title ?: other.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

/** @param cover verdeckt Überschrift, Anriss und Bild, bis [onReveal] aufgerufen wird */
@Composable
fun ArticleView(
    stored: Article, accent: Color, actions: ArticleActions, size: ArticleSize = ArticleSize.LIST, marks: List<String> = emptyList(), menu: List<Pair<String, () -> Unit>> = emptyList(),
    cover: Cover? = null, onReveal: () -> Unit = {},
) {
    val article = if (LocalPictures.current == PictureAccess.NONE) stored.copy(imageUrl = null) else stored
    // Neue Fassung, neuer Zustand: Nach einem Textwechsel steht wieder die Übersetzung da.
    var original by rememberSaveable(article.id, article.titleDe) { mutableStateOf(false) }
    val title = cover?.title ?: if (original) article.title else article.shownTitle
    val teaser = if (cover != null) (if (cover.opensDirectly) "Bild ist verdeckt. Antippen öffnet das Video." else "Ergebnis verdeckt. Antippen zum Anzeigen.") else if (original) article.teaser else article.shownTeaser
    val large = size == ArticleSize.LARGE
    val reveal = cover != null && !cover.opensDirectly
    val label = if (reveal) "Meldung aufdecken" else if (article.videoId != null) "Video öffnen" else "Artikel lesen"
    Column(Modifier.clickable(onClickLabel = label) { if (reveal) onReveal() else actions.open(article) }) {
        if (large && cover == null) Picture(article, accent, Modifier.fillMaxWidth().aspectRatio(16f / 9), RoundedCornerShape(0.dp))
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) {
                val shown = (marks + listOfNotNull(if (article.videoId != null) "Video" else null, if (article.isOpinion) "Meinung" else null)).distinct()
                if (shown.isNotEmpty()) Text(shown.joinToString(" · "), Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.Bold)
                Text(title, style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium)
                teaser?.takeIf { size != ArticleSize.HEADLINE || cover != null }?.let {
                    Text(
                        it, Modifier.padding(top = 6.dp), maxLines = when (size) { ArticleSize.LARGE -> 5; ArticleSize.LIST -> 3; else -> 2 }, overflow = TextOverflow.Ellipsis,
                        style = if (large) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!large && cover == null) Picture(article, accent, Modifier.padding(top = 2.dp).size(if (size == ArticleSize.LIST) 96.dp else 76.dp), RoundedCornerShape(10.dp))
        }
        ArticleFooter(article, accent, actions, original, onOriginal = { original = !original }, menu, if (cover == null) null else onReveal)
    }
}

/** Quelle, Uhrzeit und Kennzeichen, rechts Merken und weitere Aktionen. */
@Composable
fun ArticleFooter(article: Article, accent: Color, actions: ArticleActions, original: Boolean, onOriginal: () -> Unit, menu: List<Pair<String, () -> Unit>> = emptyList(), onReveal: (() -> Unit)? = null) {
    var expanded by remember { mutableStateOf(false) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text("${article.sourceName} · ${Formats.moment(article.published)}", style = MaterialTheme.typography.labelMedium, color = quiet)
            val notes = listOfNotNull(
                if (!article.isTranslated) null else if (original) "Originaltext" else listOfNotNull("Übersetzt", actions.credit).joinToString(" · "),
                article.imageCredit?.takeIf { article.imageUrl != null && onReveal == null }?.let { "Bild: $it" },
            )
            for (note in notes) Text(note, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = quiet)
        }
        IconButton(onClick = { actions.toggleSaved(article) }) {
            Icon(
                painterResource(if (article.saved) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark),
                contentDescription = if (article.saved) "Nicht mehr merken" else "Merken", tint = if (article.saved) accent else quiet,
            )
        }
        Box {
            IconButton(onClick = { expanded = true }) { Icon(painterResource(R.drawable.ic_more), contentDescription = "Weitere Aktionen", tint = quiet) }
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                // Teilen und Originaltext würden eine verdeckte Meldung verraten.
                val entries = (if (onReveal != null) listOf("Aufdecken" to onReveal) else listOfNotNull<Pair<String, () -> Unit>>(
                    "Teilen" to { actions.share(article) },
                    if (article.isTranslated) (if (original) "Übersetzung zeigen" else "Original zeigen") to onOriginal else null,
                )) + menu
                for ((label, run) in entries) DropdownMenuItem(text = { Text(label, style = MaterialTheme.typography.bodyLarge) }, onClick = { expanded = false; run() })
            }
        }
    }
}

/** Bild aus dem Feed. Beim Laden eine ruhige Fläche in der Kennfarbe. Ohne Bild, oder wenn es nicht zu laden ist, bleibt nur der Text. */
@Composable
fun Picture(article: Article, accent: Color, modifier: Modifier, shape: RoundedCornerShape) {
    val url = article.imageUrl ?: return
    val load = LocalPictures.current == PictureAccess.LOAD
    var failed by remember(url, load) { mutableStateOf(false) }
    if (failed) return
    Box(modifier.clip(shape).background(accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        val context = LocalContext.current
        val request = remember(url, load) { ImageRequest.Builder(context).data(url).networkCachePolicy(if (load) CachePolicy.ENABLED else CachePolicy.DISABLED).build() }
        AsyncImage(request, contentDescription = null, contentScale = ContentScale.Crop, onError = { failed = true }, modifier = Modifier.fillMaxSize())
        if (article.videoId != null) Icon(
            painterResource(R.drawable.ic_play), contentDescription = null, tint = Color.White,
            modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).padding(8.dp).size(24.dp),
        )
    }
}

@Composable
fun ScreenTitle(text: String) {
    Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.headlineMedium)
}

@Composable
fun Hint(title: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
