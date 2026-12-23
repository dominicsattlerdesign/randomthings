package de.morgennews.data

import de.morgennews.core.Cover
import de.morgennews.core.Depth
import de.morgennews.core.DepthKind
import de.morgennews.core.Edition
import de.morgennews.core.FeedAddress
import de.morgennews.core.FeedFormatException
import de.morgennews.core.FeedItem
import de.morgennews.core.FeedParser
import de.morgennews.core.GoodCandidate
import de.morgennews.core.GoodNewsFilter
import de.morgennews.core.GoodSources
import de.morgennews.core.GoodTopic
import de.morgennews.core.LanguageGuess
import de.morgennews.core.Lean
import de.morgennews.core.GameState
import de.morgennews.core.NbaBoard
import de.morgennews.core.NewsItem
import de.morgennews.core.Opinion
import de.morgennews.core.ParsedFeed
import de.morgennews.core.PatternGoodNewsFilter
import de.morgennews.core.Paywall
import de.morgennews.core.Ranking
import de.morgennews.core.RankingSettings
import de.morgennews.core.Section
import de.morgennews.core.SectionRouter
import de.morgennews.core.Source
import de.morgennews.core.SourceCatalog
import de.morgennews.core.Spoilers
import de.morgennews.core.Story
import de.morgennews.core.Taste
import de.morgennews.core.Teaser
import de.morgennews.core.Voice
import de.morgennews.core.Vote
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Rangfolge samt den Meldungen, auf die sie verweist. */
data class ShownEdition(val edition: Edition, val articles: Map<String, Article>, val hideResults: Boolean = false)

/** Die Bilder, die man beim Lesen als Erstes sieht. */
fun ShownEdition.pictures(): Set<String> = edition.run { top + lakers + today.values.flatten() + sections.values.flatMap { it.take(6) } }
    .mapNotNullTo(LinkedHashSet()) { articles[it.lead.id]?.imageUrl }

/** Ergebnis der Suche nach dem Feed einer Website oder eines Kanals. */
sealed interface FoundFeed {
    data class Found(val source: OwnSource, val newest: List<String>) : FoundFeed
    data class Failed(val reason: String) : FoundFeed
}

data class RefreshSummary(val succeeded: Int, val failed: Int)

class NewsRepository(
    private val dao: NewsDao,
    private val client: FeedClient,
    /** Die mitgelieferten Quellen. Eigene kommen über [sources] dazu. */
    val builtIn: List<Source> = SourceCatalog.all,
    private val clock: Clock = Clock.systemUTC(),
    /** Hier lässt sich ein anderer Filter einsetzen. Er bekommt alles, was der Nutzer abgelehnt hat. */
    private val goodNewsFilter: (List<GoodCandidate>) -> GoodNewsFilter = ::PatternGoodNewsFilter,
    private val selection: Flow<Selection> = flowOf(Selection()),
    /** Woher Ergebnisse und Tabelle der NBA kommen. Ohne Dienst entfallen sie. */
    private val nbaService: String? = null,
) {
    private val refreshLock = Mutex()

    val feedStates: Flow<List<FeedState>> = dao.feedStates()

    /** NBA-Ergebnisse und Tabelle, `null` vor dem ersten Abruf. */
    val nba: Flow<NbaBoard?> = dao.snapshot(NBA).map { it?.let { s -> NbaBoard.decode(s.text) } }.distinctUntilChanged()

    suspend fun article(link: String): Article? = dao.byLink(link)
    val saved: Flow<List<Article>> = dao.saved()

    /** Womit gemerkte Sportmeldungen verdeckt werden, wenn „Ergebnisse verbergen“ eingeschaltet ist. */
    val savedCovers: Flow<Map<String, Cover>> = dao.savedWithSections().map { rows ->
        rows.mapNotNull { row -> Spoilers.cover(row.plainItem())?.let { row.article.id to it } }.toMap()
    }

    private fun ArticleWithSections.plainItem() = article.let { a ->
        NewsItem(
            id = a.id, title = a.shownTitle, teaser = a.shownTeaser, source = a.sourceName, publisher = a.sourceName, lean = Lean.KEINE, published = a.published,
            sections = sections.mapNotNullTo(LinkedHashSet()) { Section.of(it.section) }, link = a.link, isVideo = a.videoId != null, hasImage = a.imageUrl != null, isOpinion = a.isOpinion,
            foreignTitle = if (a.isTranslated) a.title else null, foreignTeaser = if (a.isTranslated) a.teaser else null,
        )
    }

    val voices: Flow<List<VoiceChoice>> = dao.voices()
    val ownSources: Flow<List<OwnSource>> = dao.ownSources()
    /** Auch die ausgeschalteten. Die Ausrichtung ist die, die der Nutzer gewählt hat. */
    val sources: Flow<List<Source>> = combine(ownSources, selection) { own, selection ->
        (builtIn + own.mapNotNull(::asSource)).map { s -> selection.leans[s.url]?.let { s.copy(lean = it) } ?: s }
    }.distinctUntilChanged()
    val votes: Flow<List<StoryVote>> = dao.votes().distinctUntilChanged()

    fun taste(votes: List<StoryVote>): Taste = Taste.of(votes.mapNotNull { v -> Section.of(v.section)?.let { Vote(v.title, v.source, it, v.more) } })

    private fun asSource(own: OwnSource) = Section.of(own.section)?.let { Source(own.name, own.url, own.language, Lean.of(own.lean), setOf(it), own.isVideo) }

    /** Was der Nutzer selbst eingestellt hat und was die Ausgabe verändert. */
    private class Choices(val good: GoodJudge, voices: List<VoiceChoice>, val sources: Map<String, Source>, val selection: Selection, val votes: List<StoryVote>) {
        val followed = voices.filter { !it.muted }.mapTo(HashSet()) { it.id }
        val muted = voices.filter { it.muted }.mapTo(HashSet()) { it.id }
    }

    /** Neu gebaut wird der Filter nur nach einem Einspruch, nicht bei jeder anderen Einstellung. */
    private class GoodJudge(rejections: List<GoodRejection>, filter: (List<GoodCandidate>) -> GoodNewsFilter) {
        val rejected = rejections.mapTo(HashSet()) { it.articleId }
        val filter = filter(rejections.map { GoodCandidate(it.title, it.teaser, it.source, GoodSources.tier(it.source), it.language) })
        /** Der Filter prüft jede Fassung einer Meldung nur einmal. */
        val verdicts = HashMap<GoodCandidate, GoodTopic?>()
    }

    private val choices: Flow<Choices> = combine(
        dao.rejections().distinctUntilChanged().map { GoodJudge(it, goodNewsFilter) }, dao.voices().distinctUntilChanged(), sources, selection, votes,
    ) { good, voices, sources, selection, votes -> Choices(good, voices, sources.associateBy { it.url }, selection, votes) }

    /** Alles, wovon die Rangfolge abhängt. */
    private data class Input(val items: List<NewsItem>, val now: Long, val ranking: RankingSettings, val votes: List<StoryVote>)

    /** Die aktuelle Ausgabe. Das Merken einer Meldung ändert nichts an der Rangfolge und rechnet deshalb nicht neu. */
    fun edition(): Flow<ShownEdition> = channelFlow {
        val articles = MutableStateFlow<Map<String, Article>>(emptyMap())
        val editions = MutableStateFlow<ShownEdition?>(null)
        launch {
            combine(dao.readable(), dao.feedStates(), choices) { rows, states, choices -> Triple(rows, states.mapNotNull { it.lastSuccess }.maxOrNull(), choices) }
                .conflate()
                .map { (stored, last, choices) ->
                    val rows = withoutLogos(stored.filter { it.article.sourceUrl !in choices.selection.disabled })
                    articles.value = rows.associate { it.article.id to it.article }
                    val now = last ?: clock.millis()
                    // „Mehr davon“ wirkt erst nach dem nächsten Abruf. Sonst spränge die Seite beim Lesen um.
                    Input(rows.map { newsItem(it, choices, now) }, now, choices.selection.ranking, choices.votes.filter { it.votedAt < now })
                }
                .distinctUntilChanged()
                // Beim Übersetzen ändert sich die Datenbank im Sekundentakt. Zwischenstände werden übersprungen.
                .conflate()
                .collect { (items, now, ranking, votes) ->
                    val snapshot = articles.value
                    editions.value = ShownEdition(Ranking(ranking.copy(taste = taste(votes))).edition(items, now), snapshot)
                    delay(1_000)
                }
        }
        combine(editions.filterNotNull(), articles, dao.rejections()) { shown, latest, rejected ->
            // Ein Einspruch wirkt sofort, noch bevor neu gerechnet ist.
            ShownEdition(shown.edition.without(rejected.mapTo(HashSet()) { it.articleId }), shown.articles + latest)
        }.collect { send(it) }
    }.flowOn(Dispatchers.Default)

    /** Manche Quellen hängen an jeden Beitrag dasselbe Logo. Das ist kein Bild zur Meldung. */
    private fun withoutLogos(rows: List<ArticleWithSections>): List<ArticleWithSections> {
        val uses = rows.groupingBy { it.article.sourceUrl to it.article.imageUrl }.eachCount()
        return rows.map { row -> if (row.article.imageUrl == null || uses.getValue(row.article.sourceUrl to row.article.imageUrl) < LOGO_USES) row else row.copy(article = row.article.copy(imageUrl = null, imageCredit = null)) }
    }

    private fun Edition.without(rejected: Set<String>): Edition {
        if (rejected.isEmpty()) return this
        fun Map<Section, List<Story>>.cleaned() = mapValues { (section, stories) -> if (section == Section.GOOD_NEWS) stories.filter { it.lead.id !in rejected } else stories }
        return copy(today = today.cleaned(), sections = sections.cleaned())
    }

    private fun newsItem(row: ArticleWithSections, choices: Choices, now: Long): NewsItem {
        val a = row.article
        val source = choices.sources[a.sourceUrl]
        val plain = row.plainItem()
        val sections = plain.sections.toMutableSet()
        val author = Depth.author(a.sourceName, a.author)
        val voices = listOfNotNull(Voice.ofSource(a.sourceName), author?.let(Voice::ofAuthor))
        if (voices.any { it in choices.muted }) sections -= Section.TIEFGANG
        // Der Filter urteilt über das Original. Ein Übersetzungsfehler soll nichts durchlassen.
        val goodTopic = if (Section.GOOD_NEWS !in sections || a.id in choices.good.rejected || a.videoId != null) null
        else GoodCandidate(a.title, a.teaser, a.sourceName, GoodSources.tier(a.sourceName), a.language).let { c -> choices.good.run { verdicts.getOrPut(c) { this.filter.judge(c).topic } } }
        return plain.copy(
            publisher = source?.publisher ?: a.sourceName, lean = source?.lean ?: Lean.KEINE, sections = sections,
            goodTopic = goodTopic, kind = DepthKind.of(a.kind), minutes = a.minutes, author = author,
            // Was in der laufenden Ausgabe gelesen wird, bleibt bis zum nächsten Abruf stehen.
            seen = a.seenAt != null && a.seenAt < now, followed = voices.any { it in choices.followed },
        )
    }

    suspend fun markSeen(ids: Collection<String>) = dao.setSeen(ids, clock.millis())

    /** „Das ist keine Good News“ */
    suspend fun rejectGoodNews(article: Article) =
        dao.put(GoodRejection(article.id, article.title, article.teaser, article.sourceName, article.language, clock.millis()))

    suspend fun takeBackRejection(id: String) = dao.dropRejection(id)

    /** @param muted `null` hebt die Wahl auf. */
    suspend fun chooseVoice(id: String, muted: Boolean?) = if (muted == null) dao.dropVoice(id) else dao.put(VoiceChoice(id, muted))

    /** Sucht den offiziellen Feed. Gespeichert wird erst mit [addSource]. */
    suspend fun findFeed(input: String): FoundFeed = try {
        withContext(Dispatchers.Default) { searchFeed(input) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        FoundFeed.Failed(if (e.message?.endsWith("Fehler 404") == true) "Diese Seite gibt es nicht. Stimmt die Adresse?" else describe(e) + ".")
    }

    private suspend fun searchFeed(input: String): FoundFeed {
        val address = FeedAddress.normalize(input) ?: return FoundFeed.Failed("Das ist keine Internetadresse. Beispiel: www.beispiel.de")
        val video = FeedAddress.isYouTube(address)
        var candidates = if (video) FeedAddress.youTubeFeeds(address) else emptyList()
        if (candidates.isEmpty()) {
            val page = client.fetch(address, null, null) as? FetchResult.Loaded ?: return FoundFeed.Failed("Die Seite antwortet nicht.")
            read(page)?.let { return found(address, it, video) }
            val html = page.body.toString(Charsets.UTF_8)
            candidates = if (video) FeedAddress.youTubeFeeds(page.url, html) else FeedAddress.candidates(page.url, html)
        }
        for (candidate in candidates.take(8)) {
            val loaded = try { client.fetch(candidate, null, null) as? FetchResult.Loaded } catch (_: IOException) { null } ?: continue
            read(loaded)?.let { return found(candidate, it, video) }
        }
        return FoundFeed.Failed(if (video) "Zu diesem Kanal habe ich keinen Feed gefunden. Am sichersten klappt die Adresse der Kanalseite." else "Diese Website bietet keinen lesbaren Feed an.")
    }

    private fun read(page: FetchResult.Loaded): ParsedFeed? =
        try { FeedParser.parseFeed(page.body, page.charset).takeIf { it.items.isNotEmpty() } } catch (_: FeedFormatException) { null }

    private suspend fun found(url: String, feed: ParsedFeed, video: Boolean): FoundFeed {
        if (sources.first().any { it.url == url }) return FoundFeed.Failed("Diese Quelle ist schon dabei.")
        if (feed.items.all(Paywall::isPaid)) return FoundFeed.Failed("Hier sind alle Beiträge kostenpflichtig.")
        val language = LanguageGuess.of(feed.items.take(20).joinToString(". ") { "${it.title}. ${it.teaser.orEmpty()}" }) ?: "de"
        if (language !in LANGUAGES) return FoundFeed.Failed("Diese Sprache kann die App noch nicht übersetzen. Möglich sind Deutsch, Englisch und Spanisch.")
        // Bei einer Playlist nennt YouTube nur „Videos“, der Kanal steht als Autor an jedem Eintrag.
        val name = (if (video) feed.items.firstNotNullOfOrNull { it.author } else null) ?: feed.title.ifBlank { url.substringAfter("://").substringBefore('/').removePrefix("www.") }
        return FoundFeed.Found(OwnSource(url, name.take(60), language, Lean.KEINE.id, Section.TIEFGANG.id, video), feed.items.take(3).map { it.title })
    }

    /** Speichert die Quelle und ruft sie gleich ab. */
    suspend fun addSource(own: OwnSource) {
        dao.put(own)
        asSource(own)?.let { refresh(it) }
    }

    suspend fun removeSource(url: String) = refreshLock.withLock { dao.removeOwnSource(url) }

    /** @param at ein früherer Zeitpunkt, wenn das Entfernen rückgängig gemacht wird */
    suspend fun setSaved(id: String, saved: Boolean, at: Long? = null) = if (saved) dao.save(id, at ?: clock.millis()) else dao.unsave(id)

    /** „Mehr davon“ oder „Weniger davon“. @param more `null` nimmt die Wahl zurück */
    suspend fun vote(article: Article, section: Section, more: Boolean?) =
        if (more == null) dao.dropVote(article.id) else dao.put(StoryVote(article.id, article.shownTitle, article.sourceName, section.id, more, clock.millis()))

    suspend fun forgetVotes() = dao.dropVotes()

    /** Ruft alle Quellen ab. Fällt eine aus, laufen die übrigen weiter. */
    suspend fun refresh(): RefreshSummary = refreshLock.withLock {
        val permits = Semaphore(8)
        val disabled = selection.first().disabled
        val sources = sources.first().filter { it.url !in disabled }
        val results = coroutineScope {
            if (nbaService != null && Section.NBA !in selection.first().ranking.hidden) launch { refreshNba(nbaService) }
            sources.map { async { permits.withPermit { refresh(it, disabled) } } }.awaitAll()
        }
        for (section in Section.entries) {
            dao.dropOldFromSection(section.id, clock.millis() - Duration.ofDays(section.keepDays).toMillis())
        }
        dao.deleteUnused()
        dao.deleteUnusedTexts()
        RefreshSummary(results.count { it }, results.count { !it })
    }

    /** Fällt eine der beiden Antworten aus, bleibt dafür der letzte Stand stehen. */
    private suspend fun refreshNba(service: String) {
        suspend fun load(url: String) = try {
            (client.fetch(url, accept = FeedClient.DATA) as? FetchResult.Loaded)?.body?.toString(Charsets.UTF_8)
        } catch (_: IOException) { null }
        val old = nba.first() ?: NbaBoard()
        val games = coroutineScope { NbaBoard.gamesUrls(clock.instant(), service).map { url -> async { load(url)?.let(NbaBoard::games).orEmpty() } }.awaitAll() }.flatten().distinct()
        val table = load(NbaBoard.tableUrl(service))?.let(NbaBoard::table)
        if (games.isEmpty() && table == null) return
        // In der spielfreien Zeit bleibt der letzte Spieltag stehen.
        val known = games.mapTo(HashSet()) { Triple(it.day, it.home, it.away) }
        val kept = old.games.filter { it.state == GameState.FINAL && Triple(it.day, it.home, it.away) !in known }.sortedByDescending { it.start }.take(30)
        dao.put(Snapshot(NBA, NbaBoard(games + kept, table?.first ?: old.west, table?.second ?: old.east).encode(), clock.millis()))
    }

    private suspend fun refresh(source: Source, disabled: Set<String> = emptySet()): Boolean {
        val now = clock.millis()
        val old = dao.feedState(source.url) ?: FeedState(source.url)
        return try {
            when (val result = client.fetch(source.url, old.etag, old.lastModified)) {
                FetchResult.NotModified -> dao.put(old.copy(lastAttempt = now, lastSuccess = now, error = null))
                is FetchResult.Loaded -> {
                    val items = withContext(Dispatchers.Default) { FeedParser.parse(result.body, result.charset) }
                    store(source, items, now, disabled)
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

    private suspend fun store(source: Source, items: List<FeedItem>, now: Long, disabled: Set<String>) {
        val articles = mutableListOf<Article>()
        val sections = mutableListOf<ArticleSection>()
        for (item in items) {
            // Bei eigenen Quellen zeigt YouTube Shorts mit an, in „Tiefgang“ haben sie nichts verloren.
            if (source.isVideo && "/shorts/" in item.link) continue
            if (Paywall.isPaid(item)) continue
            val published = minOf(item.published?.toEpochMilli() ?: now, now)
            val fitting = SectionRouter.sectionsFor(source, item)
                .filter { published > now - Duration.ofDays(it.keepDays).toMillis() }
            if (fitting.isEmpty()) continue
            val id = articleId(item.link)
            articles += Article(
                id = id, link = item.link, title = item.title,
                // Videobeschreibungen bestehen meist aus Eigenwerbung und Links.
                teaser = item.teaser.takeUnless { source.isVideo }?.let { Teaser.clean(it, item.title, source.name) },
                imageUrl = item.imageUrl, imageCredit = item.imageCredit, author = item.author,
                sourceName = source.name, sourceUrl = source.url, language = LanguageGuess.actual(source.language, item.title, item.teaser),
                videoId = item.videoId, published = published, isOpinion = Opinion.isOpinion(item),
                kind = if (Section.TIEFGANG in fitting) Depth.kind(source.name, item)?.id else null, minutes = Depth.minutes(item.words),
            )
            fitting.mapTo(sections) { ArticleSection(id, it.id) }
        }
        dao.store(articles, sections)
        if (disabled.isNotEmpty()) for (a in articles) dao.adopt(a.id, source.url, source.name, disabled)
    }

    internal fun describe(e: Exception): String = when (e) {
        is UnknownHostException -> "Keine Verbindung zur Quelle"
        is InterruptedIOException -> "Zeitlimit überschritten"
        is FeedFormatException -> e.message ?: "Kein lesbarer Feed"
        is IOException -> e.message?.takeIf { it.startsWith("Server") || it.startsWith("Feed") } ?: "Verbindung fehlgeschlagen"
        else -> "Unerwarteter Fehler (${e.javaClass.simpleName})"
    }

    companion object {
        private const val LOGO_USES = 3
        private const val NBA = "nba"
        private val LANGUAGES = setOf("de", "en", "es")
        private val tracking = Regex("^(utm_\\w+|at_\\w+|wt_\\w+|xtor|ref|cmp|fbclid)=", RegexOption.IGNORE_CASE)

        fun articleId(link: String): String {
            val base = link.substringBefore('#')
            val query = base.substringAfter('?', "").split('&').filter { it.isNotEmpty() && !tracking.containsMatchIn(it) }
            return base.substringBefore('?').trimEnd('/') + if (query.isEmpty()) "" else "?" + query.joinToString("&")
        }
    }
}
