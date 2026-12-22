package de.morgennews

import android.app.Application
import de.morgennews.data.FeedClient
import de.morgennews.data.NewsDatabase
import de.morgennews.data.NewsRepository
import de.morgennews.translation.ArticleTranslator
import de.morgennews.translation.MozillaLanguagePack

class MorgenNewsApp : Application() {
    private val dao by lazy { NewsDatabase.open(this).dao() }
    val repository: NewsRepository by lazy { NewsRepository(dao, FeedClient()) }

    /** Hier wird festgelegt, welches Übersetzungsprogramm die App benutzt. */
    val translator: ArticleTranslator by lazy {
        val languages = repository.sources.map { it.language }.toSet() - "de" - ArticleTranslator.UNKNOWN_LANGUAGE
        ArticleTranslator(dao, MozillaLanguagePack(this), languages)
    }
}
