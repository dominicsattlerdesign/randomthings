package de.morgennews.translation

import de.morgennews.core.HeadlineTranslator
import de.morgennews.core.LanguageGuess
import de.morgennews.core.Matches
import de.morgennews.core.RecapKind
import de.morgennews.core.Section
import de.morgennews.data.Article
import de.morgennews.data.NewsDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Übersetzt gespeicherte Meldungen nach und nach. Jede wird nur einmal übersetzt, das Ergebnis bleibt in der Datenbank. */
class ArticleTranslator(private val dao: NewsDao, val pack: LanguagePack, private val languages: Set<String>) {
    private val translator = HeadlineTranslator(pack)
    private val running = Mutex()

    val pending: Flow<Int> = dao.untranslatedCount(MAX_TRIES)

    suspend fun translatePending(allowMobileData: Boolean = false) = running.withLock {
        pack.prepare(languages, allowMobileData)
        if (pack.state.value != PackState.Ready) return@withLock
        try {
            while (true) {
                val batch = dao.untranslated(MAX_TRIES, limit = 20)
                if (batch.isEmpty()) break
                for (article in batch) translate(article)
            }
        } catch (_: TranslatorUnavailable) {
            // Der nächste Durchlauf versucht es wieder.
        } finally {
            pack.release()
        }
    }

    private suspend fun translate(article: Article) {
        try {
            val language = if (article.language != UNKNOWN_LANGUAGE) article.language else {
                val found = LanguageGuess.of(listOfNotNull(article.title, article.teaser).joinToString(". "))
                    ?: return dao.countFailedTranslation(article.id)
                dao.setLanguage(article.id, found)
                found
            }
            if (language == "de") return
            val sections = dao.sectionsOf(article.id).mapNotNull(Section::of).toSet()
            // „PACERS at LAKERS | FULL GAME HIGHLIGHTS“ folgt einem festen Muster, das braucht keinen Übersetzer.
            if (article.videoId != null) Matches.of(article.title, sections)?.takeIf { it.kind != RecapKind.OTHER }?.let {
                return dao.setTranslation(article.id, article.title, article.teaser, it.germanTitle, null)
            }
            val title = translator.translate(article.title, language, sections) ?: return dao.countFailedTranslation(article.id)
            // Misslingt nur der Anriss, bleibt er weg. Die Überschrift ist trotzdem brauchbar.
            val teaser = article.teaser?.let { translator.translate(it, language, sections) }
            dao.setTranslation(article.id, article.title, article.teaser, title, teaser)
        } catch (e: CancellationException) {
            throw e
        } catch (e: TranslatorUnavailable) {
            throw e
        } catch (_: Exception) {
            dao.countFailedTranslation(article.id)
        }
    }

    companion object {
        /** Sprache eines eigenen Feeds, bevor sie erkannt wurde. */
        const val UNKNOWN_LANGUAGE = "auto"
        const val MAX_TRIES = 2
    }
}
