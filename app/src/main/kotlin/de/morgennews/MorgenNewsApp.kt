package de.morgennews

import android.app.Application
import coil3.SingletonImageLoader
import de.morgennews.data.FeedClient
import de.morgennews.data.NewsDatabase
import de.morgennews.data.NewsRepository
import de.morgennews.data.Settings
import de.morgennews.translation.ArticleTranslator
import de.morgennews.translation.MozillaLanguagePack

class MorgenNewsApp : Application(), SingletonImageLoader.Factory by Pictures {
    val crashReport by lazy { CrashReport(this) }

    override fun onCreate() {
        super.onCreate()
        crashReport.install()
    }

    private val dao by lazy { NewsDatabase.open(this).dao() }
    val settings by lazy { Settings(this) }
    val repository: NewsRepository by lazy { NewsRepository(dao, FeedClient()) }

    /** Hier wird festgelegt, welches Übersetzungsprogramm die App benutzt. */
    val translator: ArticleTranslator by lazy {
        val languages = repository.builtIn.map { it.language }.toSet() - "de" - ArticleTranslator.UNKNOWN_LANGUAGE
        ArticleTranslator(dao, MozillaLanguagePack(this), languages)
    }
}
