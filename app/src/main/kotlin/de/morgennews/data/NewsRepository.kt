package de.morgennews.data

import de.morgennews.core.Edition
import de.morgennews.core.FeedFormatException
import de.morgennews.core.FeedItem
import de.morgennews.core.FeedParser
import de.morgennews.core.LanguageGuess
import de.morgennews.core.Lean
import de.morgennews.core.NewsItem
import de.morgennews.core.Opinion
import de.morgennews.core.Paywall
import de.morgennews.core.Ranking
import de.morgennews.core.Section
import de.morgennews.core.SectionRouter
import de.morgennews.core.Source
import de.morgennews.core.SourceCatalog
import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException
import java.time.Clock
import java.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Rangfolge samt den Meldungen, auf die sie verweist. */
data class ShownEdition(val edition: Edition, val articles: Map<String, Article>)

data class RefreshSummary(val succeeded: Int, val failed: Int)

class NewsRepository(
    private val dao: NewsDao,
    private val client: FeedClient,
    val sources: List<Source> = SourceCatalog.all,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val refreshLock = Mutex()

    val feedStates: Flow<List<FeedState>> = dao.feedStates()
    val saved: Flow<List<Article>> = dao.saved()

    private val byUrl = sources.associateBy { it.url }

    /** Die aktuelle Ausgabe. Das Merken einer Meldung ändert nichts an der Rangfolge und rechnet deshalb nicht neu. */
    fun edition(ranking: Ranking = Ranking()): Flow<ShownEdition> = channelFlow {
        val articles = MutableStateFlow<Map<String, Article>>(emptyMap())
        val editions = MutableStateFlow<ShownEdition?>(null)
        launch {
            combine(dao.readable(), dao.feedStates()) { rows, states -> rows to states.mapNotNull { it.lastSuccess }.maxOrNull() }
                .map { (rows, last) ->
                    articles.value = rows.associate { it.article.id to it.article }
                    rows.map(::newsItem) to (last ?: clock.millis())
                }
                .distinctUntilChanged()
                // Beim Übersetzen ändert sich die Datenbank im Sekundentakt. Zwischenstände werden übersprungen.
                .conflate()
                .collect { (items, now) ->
                    val snapshot = articles.value
                    editions.value = ShownEdition(ranking.edition(items, now), snapshot)
                    delay(1_000)
                }
        }
        combine(editions.filterNotNull(), articles) { shown, latest -> shown.copy(articles = shown.articles + latest) }.collect { send(it) }
    }.flowOn(Dispatchers.Default)

    private fun newsItem(row: ArticleWithSections): NewsItem {
        val a = row.article
        val source = byUrl[a.sourceUrl]
        return NewsItem(
            id = a.id, title = a.shownTitle, teaser = a.shownTeaser, source = a.sourceName, publisher = source?.publisher ?: a.sourceName,
            lean = source?.lean ?: Lean.KEINE, published = a.published, sections = row.sections.mapNotNullTo(LinkedHashSet()) { Section.of(it.section) },
            link = a.link, isVideo = a.videoId != null, hasImage = a.imageUrl != null, isOpinion = a.isOpinion,
        )
    }

    suspend fun setSaved(id: String, saved: Boolean) = dao.setSaved(id, saved)

    /** Ruft alle Quellen ab. Fällt eine aus, laufen die übrigen weiter. */
    suspend fun refresh(): RefreshSummary = refreshLock.withLock {
        val permits = Semaphore(8)
        val results = coroutineScope {
            sources.map { async { permits.withPermit { refresh(it) } } }.awaitAll()
        }
        for (section in Section.entries) {
            dao.dropOldFromSection(section.id, clock.millis() - Duration.ofDays(section.keepDays).toMillis())
        }
        dao.deleteUnused()
        RefreshSummary(results.count { it }, results.count { !it })
    }

    private suspend fun refresh(source: Source): Boolean {
        val now = clock.millis()
        val old = dao.feedState(source.url) ?: FeedState(source.url)
        return try {
            when (val result = client.fetch(source.url, old.etag, old.lastModified)) {
                FetchResult.NotModified -> dao.put(old.copy(lastAttempt = now, lastSuccess = now, error = null))
                is FetchResult.Loaded -> {
                    val items = withContext(Dispatchers.Default) { FeedParser.parse(result.body, result.charset) }
                    store(source, items, now)
                    dao.put(FeedState(source.url, result.etag, result.lastModified, now, now, items.size, null))
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            dao.put(old.copy(lastAttempt = now, error = describe(e)))
            false
        }
    }

    private suspend fun store(source: Source, items: List<FeedItem>, now: Long) {
        val articles = mutableListOf<Article>()
        val sections = mutableListOf<ArticleSection>()
        for (item in items) {
            if (Paywall.isPaid(item)) continue
            val published = minOf(item.published?.toEpochMilli() ?: now, now)
            val fitting = SectionRouter.sectionsFor(source, item)
                .filter { published > now - Duration.ofDays(it.keepDays).toMillis() }
            if (fitting.isEmpty()) continue
            val id = articleId(item.link)
            articles += Article(
                id = id, link = item.link, title = item.title,
                // Videobeschreibungen bestehen meist aus Eigenwerbung und Links.
                teaser = item.teaser.takeUnless { source.isVideo },
                imageUrl = item.imageUrl, imageCredit = item.imageCredit, author = item.author,
                sourceName = source.name, sourceUrl = source.url, language = LanguageGuess.actual(source.language, item.title, item.teaser),
                videoId = item.videoId, published = published, isOpinion = Opinion.isOpinion(item),
            )
            fitting.mapTo(sections) { ArticleSection(id, it.id) }
        }
        dao.store(articles, sections)
    }

    private fun describe(e: Exception): String = when (e) {
        is UnknownHostException -> "Keine Verbindung zur Quelle"
        is InterruptedIOException -> "Zeitlimit überschritten"
        is FeedFormatException -> e.message ?: "Kein lesbarer Feed"
        is IOException -> e.message?.takeIf { it.startsWith("Server") || it.startsWith("Feed") } ?: "Verbindung fehlgeschlagen"
        else -> "Unerwarteter Fehler (${e.javaClass.simpleName})"
    }

    companion object {
        private val tracking = Regex("^(utm_\\w+|at_\\w+|wt_\\w+|xtor|ref|cmp|fbclid)=", RegexOption.IGNORE_CASE)

        fun articleId(link: String): String {
            val base = link.substringBefore('#')
            val query = base.substringAfter('?', "").split('&').filter { it.isNotEmpty() && !tracking.containsMatchIn(it) }
            return base.substringBefore('?').trimEnd('/') + if (query.isEmpty()) "" else "?" + query.joinToString("&")
        }
    }
}
