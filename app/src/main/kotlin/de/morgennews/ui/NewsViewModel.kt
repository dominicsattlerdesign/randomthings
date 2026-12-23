package de.morgennews.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.morgennews.core.Cover
import de.morgennews.core.Edition
import de.morgennews.core.FocusStrength
import de.morgennews.core.FocusTopic
import de.morgennews.core.Keyword
import de.morgennews.core.Lean
import de.morgennews.core.MorningSettings
import de.morgennews.core.Section
import de.morgennews.core.Source
import de.morgennews.core.Taste
import de.morgennews.data.Article
import de.morgennews.data.FeedState
import de.morgennews.data.FoundFeed
import de.morgennews.data.Look
import de.morgennews.data.NewsRepository
import de.morgennews.data.OwnSource
import de.morgennews.data.SectionPlan
import de.morgennews.data.Selection
import de.morgennews.data.Settings
import de.morgennews.data.ShownEdition
import de.morgennews.data.VoiceChoice
import de.morgennews.morning.Morning
import de.morgennews.translation.ArticleTranslator
import de.morgennews.translation.PackState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import de.morgennews.core.NbaBoard
import de.morgennews.data.ArticleReader
import de.morgennews.data.ReaderState
import de.morgennews.weather.WeatherProblem
import de.morgennews.weather.WeatherStation

class NewsViewModel(private val repository: NewsRepository, private val translator: ArticleTranslator, private val settings: Settings, private val morningEdition: Morning? = null,
    private val reader: ArticleReader? = null, private val station: WeatherStation? = null) : ViewModel() {
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing

    /** Nach einem Abruf, bei dem keine einzige Quelle erreichbar war. */
    private val _offline = MutableStateFlow(false)
    val offline: StateFlow<Boolean> = _offline

    val sources: StateFlow<List<Source>> = repository.sources.asState(repository.builtIn)
    val ownSources: StateFlow<List<OwnSource>> = repository.ownSources.asState(emptyList())
    val voices: StateFlow<List<VoiceChoice>> = repository.voices.asState(emptyList())

    /** Eine kurze Bestätigung am unteren Rand, die sich rückgängig machen lässt. */
    class Notice(val text: String, val undo: suspend () -> Unit)
    private val _notice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = _notice

    fun noticeShown(notice: Notice, takeBack: Boolean) {
        _notice.compareAndSet(notice, null)
        if (takeBack) viewModelScope.launch { notice.undo() }
    }

    /** `null`, solange die Einstellungen noch nicht gelesen sind. */
    val look: StateFlow<Look?> = settings.look.map { it as Look? }.asState(null)
    val sections: StateFlow<SectionPlan?> = settings.sections.map { it as SectionPlan? }.asState(null)
    val selection: StateFlow<Selection?> = settings.selection.map { it as Selection? }.asState(null)
    /** „Mehr davon“ und „Weniger davon“ je Meldung */
    val votes: StateFlow<Map<String, Boolean>> = repository.votes.map { v -> v.associate { it.articleId to it.more } }.asState(emptyMap())
    val taste: StateFlow<Taste> = repository.votes.map(repository::taste).asState(Taste.NONE)

    fun setLook(look: Look) = change { setLook(look) }
    fun setSections(plan: SectionPlan) = change { setSections(plan) }
    fun setFocusStrength(strength: FocusStrength) = change { setFocusStrength(strength) }
    fun setTopics(topics: List<FocusTopic>?) = change { setTopics(topics) }
    fun setKeyword(word: Keyword, always: Boolean?) = change { setKeyword(word, always) }
    fun setLean(url: String, lean: Lean) = change { setLean(url, lean) }
    fun setSourceEnabled(url: String, enabled: Boolean) = change { setEnabled(url, enabled) }
    private fun change(edit: suspend Settings.() -> Unit) { viewModelScope.launch { settings.edit() } }

    fun vote(article: Article, section: Section, more: Boolean) {
        val before = votes.value[article.id]
        val now = more.takeIf { it != before }
        viewModelScope.launch {
            repository.vote(article, section, now)
            _notice.value = Notice(
                when (now) { true -> "Ab dem nächsten Abruf zeige ich etwas mehr davon."; false -> "Ab dem nächsten Abruf zeige ich etwas weniger davon."; null -> "Wahl aufgehoben." },
            ) { repository.vote(article, section, before) }
        }
    }

    fun forgetVotes() {
        viewModelScope.launch { repository.forgetVotes() }
    }
    val saved: StateFlow<List<Article>> = repository.saved.asState(emptyList())
    /** `null`, solange nicht feststeht, was verdeckt sein muss. */
    val savedCovers: StateFlow<Map<String, Cover>?> = combine(repository.savedCovers, settings.hideResults) { covers, hide -> (if (hide) covers else emptyMap()) as Map<String, Cover>? }.asState(null)
    val hideResults: StateFlow<Boolean> = settings.hideResults.asState(false)

    fun setHideResults(hide: Boolean) {
        viewModelScope.launch { settings.setHideResults(hide) }
    }

    /** `null`, solange die Einstellungen noch nicht gelesen sind. */
    val morning: StateFlow<MorningSettings?> = settings.morning.map { it as MorningSettings? }.asState(null)
    val deliveries: StateFlow<List<Settings.Delivery>> = settings.deliveries.asState(emptyList())
    val welcomed: StateFlow<Boolean?> = settings.welcomed.map { it as Boolean? }.asState(null)

    /** Die Wecker stellt die App selbst um, sobald sich die Einstellung ändert. */
    fun setMorning(morning: MorningSettings) {
        viewModelScope.launch { settings.setMorning(morning) }
    }

    fun tryNotification() {
        viewModelScope.launch(Dispatchers.Default) { morningEdition?.show(null) }
    }

    fun setWelcomed() {
        viewModelScope.launch { settings.setWelcomed() }
    }

    /** Die Sparte, die eine angetippte Benachrichtigung öffnen will. */
    private val _requested = MutableStateFlow<Section?>(null)
    val requested: StateFlow<Section?> = _requested
    fun open(section: Section) { _requested.value = section }
    fun opened() { _requested.value = null }

    val feedStates: StateFlow<Map<String, FeedState>> = repository.feedStates.map { s -> s.associateBy { it.url } }.asState(emptyMap())
    val lastUpdate: StateFlow<Long?> = repository.feedStates.map { s -> s.mapNotNull { it.lastSuccess }.maxOrNull() }.asState(null)

    val languagePack: StateFlow<PackState> = translator.pack.state
    val untranslated: StateFlow<Int> = translator.pending.asState(0)
    val translationCredit: String? = translator.pack.credit
    val translationNotice: String = translator.pack.legalNotice
    private var translation: Job? = null

    /** `null`, solange die Datenbank noch nicht geantwortet hat. */
    val edition: StateFlow<ShownEdition?> = combine(repository.edition(), settings.hideResults) { shown, hide -> shown.copy(hideResults = hide) as ShownEdition? }.asState(null)

    /** Sparten mit Meldungen, die beim letzten Besuch noch nicht da waren. */
    val unseen: StateFlow<Set<Section>> = combine(edition.filterNotNull(), settings.visited) { shown, visited ->
        Section.entries.filterTo(HashSet()) { section -> shown.edition.leadsOf(section).any { Settings.fingerprint(it) !in visited.getValue(section) } }
    }.asState(emptySet())

    fun markVisited(section: Section, shown: Edition) {
        viewModelScope.launch { settings.markVisited(section, shown.leadsOf(section)) }
    }

    private fun Edition.leadsOf(section: Section) = (if (section == Section.HEUTE) top else sections[section].orEmpty()).map { it.lead.id }

    fun refresh() {
        if (!_refreshing.compareAndSet(expect = false, update = true)) return
        refreshWeather(force = true)
        viewModelScope.launch {
            try {
                _offline.value = repository.refresh().succeeded == 0
            } finally {
                _refreshing.value = false
            }
            translate()
        }
    }

    /** Beim Öffnen nur abrufen, wenn der letzte Versuch eine Weile her ist. */
    fun refreshIfStale() {
        viewModelScope.launch {
            val last = repository.feedStates.first().maxOfOrNull { it.lastAttempt } ?: 0
            // Liegt der letzte Versuch in der Zukunft, war die Uhr verstellt.
            if (System.currentTimeMillis() - last !in 0..STALE_MILLIS) refresh() else translate()
        }
    }

    /** Der zum Lesen geöffnete Artikel. Das Lesezeichen folgt der Datenbank. */
    private val opened = MutableStateFlow<Article?>(null)
    private val _reading = MutableStateFlow<ReaderState>(ReaderState.Loading)
    val reading: StateFlow<ReaderState> = _reading
    val openArticle: StateFlow<Article?> = combine(opened, repository.saved) { article, saved -> article?.copy(saved = saved.any { it.id == article.id }) }.asState(null)
    private var readingJob: Job? = null

    fun read(article: Article) {
        val reader = reader ?: return
        _reading.value = ReaderState.Loading
        opened.value = article
        readingJob?.cancel()
        // Prüft die Sprachpakete, falls das seit dem Start der App noch nicht geschehen ist.
        if (languagePack.value != PackState.Ready) translate()
        readingJob = viewModelScope.launch { reader.read(article).collect { _reading.value = it } }
    }

    fun closeArticle() {
        readingJob?.cancel()
        opened.value = null
    }

    /** Eine im Widget angetippte Meldung. */
    private val _requestedArticle = MutableStateFlow<Article?>(null)
    val requestedArticle: StateFlow<Article?> = _requestedArticle
    fun openLink(link: String) { viewModelScope.launch { _requestedArticle.value = repository.article(link) } }
    fun linkOpened() { _requestedArticle.value = null }

    val nba: StateFlow<NbaBoard?> = repository.nba.asState(null)

    private val locationAllowed = MutableStateFlow(station?.permitted() == true)
    private val weatherProblem = MutableStateFlow<WeatherProblem?>(null)
    val showWeather: StateFlow<Boolean> = settings.weather.map { it == true }.asState(false)
    val weather: StateFlow<WeatherView> = if (station == null) MutableStateFlow(WeatherView.Hidden) else
        combine(settings.weather, locationAllowed, station.report, weatherProblem) { wanted, allowed, report, problem ->
            when {
                wanted == false -> WeatherView.Hidden
                wanted == null -> WeatherView.Ask
                !allowed -> WeatherView.NotPermitted
                report != null -> WeatherView.Shown(report)
                problem != null -> WeatherView.Problem(problem)
                else -> WeatherView.Loading
            }
        }.asState(WeatherView.Hidden)
    private var weatherJob: Job? = null

    fun setWeather(show: Boolean) {
        viewModelScope.launch {
            settings.setWeather(show)
            if (show) refreshWeather() else station?.forget()
        }
    }

    /** Nach der Frage von Android, egal wie sie beantwortet wurde. */
    fun weatherAnswered() = setWeather(true)

    /** Wird nur aufgerufen, während die App zu sehen ist. */
    fun refreshWeather(force: Boolean = false) {
        val station = station ?: return
        locationAllowed.value = station.permitted()
        if (weatherJob?.isActive == true) return
        weatherJob = viewModelScope.launch {
            if (settings.weather.first() != true || !station.permitted()) return@launch
            if (force) weatherProblem.value = null
            weatherProblem.value = station.refresh(force)
        }
    }

    /** Bricht die Standortabfrage ab, sobald die App nicht mehr zu sehen ist. */
    fun stopWeather() { weatherJob?.cancel() }

    /** Übersetzt im Hintergrund, was noch fehlt, und lädt beim ersten Mal die Sprachpakete. */
    fun translate() {
        if (translation?.isActive == true) return
        translation = viewModelScope.launch(Dispatchers.Default) { translator.translatePending() }
    }

    fun retryTranslation() {
        translator.pack.retry()
        translate()
    }

    fun loadLanguagesOverMobileData() {
        val waiting = translation
        translation = viewModelScope.launch(Dispatchers.Default) {
            waiting?.cancelAndJoin()
            translator.translatePending(allowMobileData = true)
        }
    }

    fun toggleSaved(article: Article) {
        viewModelScope.launch {
            repository.setSaved(article.id, !article.saved)
            if (article.saved) _notice.value = Notice("Nicht mehr gemerkt.") { repository.setSaved(article.id, true, article.savedAt) }
        }
    }

    fun markSeen(ids: Set<String>) {
        viewModelScope.launch { repository.markSeen(ids) }
    }

    fun rejectGoodNews(article: Article) {
        viewModelScope.launch {
            repository.rejectGoodNews(article)
            _notice.value = Notice("Entfernt. Ähnliches prüfe ich ab jetzt strenger.") { repository.takeBackRejection(article.id) }
        }
    }

    fun chooseVoice(id: String, muted: Boolean?) {
        viewModelScope.launch { repository.chooseVoice(id, muted) }
    }

    suspend fun findFeed(address: String): FoundFeed = repository.findFeed(address)

    fun addSource(source: OwnSource) {
        viewModelScope.launch { repository.addSource(source); translate() }
    }

    fun removeSource(url: String) {
        viewModelScope.launch { repository.removeSource(url); settings.forget(url) }
    }

    private fun <T> kotlinx.coroutines.flow.Flow<T>.asState(initial: T) =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    private companion object {
        const val STALE_MILLIS = 30 * 60 * 1000L
    }
}
