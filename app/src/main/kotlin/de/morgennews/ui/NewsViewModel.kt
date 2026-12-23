package de.morgennews.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.morgennews.core.Cover
import de.morgennews.core.Edition
import de.morgennews.core.MorningSettings
import de.morgennews.core.Section
import de.morgennews.core.Source
import de.morgennews.data.Article
import de.morgennews.data.FeedState
import de.morgennews.data.FoundFeed
import de.morgennews.data.NewsRepository
import de.morgennews.data.OwnSource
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

class NewsViewModel(private val repository: NewsRepository, private val translator: ArticleTranslator, private val settings: Settings, private val morningEdition: Morning? = null) : ViewModel() {
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing

    /** Nach einem Abruf, bei dem keine einzige Quelle erreichbar war. */
    private val _offline = MutableStateFlow(false)
    val offline: StateFlow<Boolean> = _offline

    val sources: StateFlow<List<Source>> = repository.sources.asState(repository.builtIn)
    val ownSources: StateFlow<List<OwnSource>> = repository.ownSources.asState(emptyList())
    val voices: StateFlow<List<VoiceChoice>> = repository.voices.asState(emptyList())

    /** Die zuletzt mit „Das ist keine Good News“ entfernte Meldung, solange der Hinweis dazu sichtbar ist. */
    private val _rejected = MutableStateFlow<Article?>(null)
    val rejected: StateFlow<Article?> = _rejected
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
        viewModelScope.launch { repository.setSaved(article.id, !article.saved) }
    }

    fun markSeen(ids: Set<String>) {
        viewModelScope.launch { repository.markSeen(ids) }
    }

    fun rejectGoodNews(article: Article) {
        viewModelScope.launch {
            repository.rejectGoodNews(article)
            _rejected.value = article
        }
    }

    fun rejectionShown(article: Article, takeBack: Boolean) {
        _rejected.compareAndSet(article, null)
        if (takeBack) viewModelScope.launch { repository.takeBackRejection(article.id) }
    }

    fun chooseVoice(id: String, muted: Boolean?) {
        viewModelScope.launch { repository.chooseVoice(id, muted) }
    }

    suspend fun findFeed(address: String): FoundFeed = repository.findFeed(address)

    fun addSource(source: OwnSource) {
        viewModelScope.launch { repository.addSource(source); translate() }
    }

    fun removeSource(url: String) {
        viewModelScope.launch { repository.removeSource(url) }
    }

    private fun <T> kotlinx.coroutines.flow.Flow<T>.asState(initial: T) =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    private companion object {
        const val STALE_MILLIS = 30 * 60 * 1000L
    }
}
