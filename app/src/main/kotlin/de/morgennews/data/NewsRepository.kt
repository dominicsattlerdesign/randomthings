package de.morgennews.data

import de.morgennews.core.FeedFormatException
import de.morgennews.core.FeedItem
import de.morgennews.core.FeedParser
import de.morgennews.core.Paywall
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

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

    /** Hauptmeldung plus bis zu 20 weitere. Die Auswahl nach Punkten folgt in Schritt 4. */
    fun section(section: Section): Flow<List<Article>> =
        dao.section(section.id, clock.millis() - Duration.ofDays(section.keepDays).toMillis(), limit = 21)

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
                sourceName = source.name, sourceUrl = source.url, language = source.language,
                videoId = item.videoId, published = published,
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
