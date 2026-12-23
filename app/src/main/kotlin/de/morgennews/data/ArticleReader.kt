package de.morgennews.data

import de.morgennews.core.ArticleBlock
import de.morgennews.core.ArticleText
import de.morgennews.core.LanguageGuess
import de.morgennews.translation.ArticleTranslator
import de.morgennews.translation.PackState
import de.morgennews.translation.TranslatorUnavailable
import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException
import java.time.Clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

sealed interface ReaderState {
    data object Loading : ReaderState

    /** @param reason ganzer Satz für den Nutzer */
    data class Failed(val reason: String) : ReaderState

    /**
     * @param german übersetzte Absätze, soweit schon fertig. `null` bei deutschen Artikeln.
     * @param untranslatable Für diese Sprache gibt es keine Übersetzung, der Text bleibt im Original.
     */
    data class Shown(val text: ArticleText, val german: List<ArticleBlock>? = null, val partial: Boolean = false, val untranslatable: Boolean = false) : ReaderState {
        val complete: Boolean get() = german == null || german.size == text.blocks.size
    }
}

/** Holt einen Artikel beim Antippen, zieht den Text heraus und übersetzt ihn auf dem Gerät. */
class ArticleReader(private val dao: NewsDao, private val client: FeedClient, private val translator: ArticleTranslator, private val clock: Clock = Clock.systemUTC()) {
    /** Endet, sobald der Artikel vollständig dasteht. Fehlt noch ein Sprachpaket, wartet er darauf. */
    fun read(article: Article): Flow<ReaderState> = flow {
        emit(ReaderState.Loading)
        val stored = try { load(article) } catch (e: IOException) { return@flow emit(ReaderState.Failed(describe(e))) }
            ?: return@flow emit(ReaderState.Failed("Auf der Seite von ${article.sourceName} konnte ich keinen Artikeltext finden."))
        val text = ArticleText.decode(stored.text, stored.partial)
        if (stored.language == "de") return@flow emit(ReaderState.Shown(text, partial = text.partial))
        if (!translator.canTranslate(stored.language)) return@flow emit(ReaderState.Shown(text, partial = text.partial, untranslatable = true))
        stored.german?.let { return@flow emit(ReaderState.Shown(text, ArticleText.decode(it).blocks, text.partial)) }

        var german = emptyList<ArticleBlock>()
        emit(ReaderState.Shown(text, german, text.partial))
        val sections = translator.sectionsOf(article.id)
        while (german.size < text.blocks.size) {
            translator.pack.state.first { it == PackState.Ready }
            try {
                translator.translateText(text.blocks.drop(german.size).map { it.text }, stored.language, sections) { paragraph ->
                    german = german + text.blocks[german.size].copy(text = paragraph)
                    emit(ReaderState.Shown(text, german, text.partial))
                }
            } catch (_: TranslatorUnavailable) {
                // Der Grund steht im Zustand des Sprachpakets. Nach „Erneut versuchen“ geht es beim nächsten Absatz weiter.
            } catch (_: IOException) {
                // Ein einzelner Absatz, an dem das Programm scheitert, bleibt im Original.
                german = german + text.blocks[german.size]
                emit(ReaderState.Shown(text, german, text.partial))
            }
        }
        dao.put(stored.copy(german = ArticleText(german).encode()))
    }.flowOn(Dispatchers.Default)

    /** Ein vor Kurzem geladener Text gilt weiter. Ist er älter, wird nachgesehen, ob sich etwas geändert hat. */
    private suspend fun load(article: Article): StoredText? {
        val old = dao.text(article.id)
        if (old != null && clock.millis() - old.fetchedAt in 0..FRESH_MILLIS) return old
        val page = try {
            client.fetch(article.link, accept = FeedClient.PAGES) as? FetchResult.Loaded
        } catch (e: IOException) {
            return old ?: throw e
        }
        val text = page?.let { withContext(Dispatchers.Default) { ArticleText.of(it.body, it.charset, it.url, article.title) } } ?: return old
        val encoded = text.encode()
        val language = LanguageGuess.of(text.blocks.joinToString(" ") { it.text }) ?: article.language
        val fresh = StoredText(article.id, encoded, language, text.partial, clock.millis(), old?.german?.takeIf { old.text == encoded })
        dao.put(fresh)
        return fresh
    }

    private fun describe(e: IOException) = when {
        e is UnknownHostException -> "Keine Verbindung. Der ganze Artikel lässt sich nur mit Internet laden."
        e is InterruptedIOException -> "Die Seite antwortet zu langsam."
        e.message?.startsWith("Server") == true -> "Die Seite lässt sich nicht in der App laden (${e.message})."
        else -> "Die Seite ließ sich nicht laden."
    }

    private companion object {
        const val FRESH_MILLIS = 60 * 60 * 1000L
    }
}
