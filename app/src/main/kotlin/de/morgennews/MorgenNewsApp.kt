package de.morgennews

import android.app.Application
import coil3.SingletonImageLoader
import de.morgennews.data.FeedClient
import de.morgennews.data.NewsDatabase
import de.morgennews.data.NewsRepository
import de.morgennews.data.Settings
import de.morgennews.morning.Morning
import de.morgennews.translation.ArticleTranslator
import de.morgennews.translation.MozillaLanguagePack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MorgenNewsApp : Application(), SingletonImageLoader.Factory by Pictures {
    val crashReport by lazy { CrashReport(this) }

    override fun onCreate() {
        super.onCreate()
        crashReport.install()
        // Stellt die Wecker bei jedem Start der App und sobald sich eine Uhrzeit ändert.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { settings.morning.collect(morning::schedule) }
    }

    private val dao by lazy { NewsDatabase.open(this).dao() }
    val settings by lazy { Settings(this) }
    val repository: NewsRepository by lazy { NewsRepository(dao, FeedClient(), selection = settings.selection) }

    val morning: Morning by lazy { Morning(this, repository, translator, settings) }

    /** Hier wird festgelegt, welches Übersetzungsprogramm die App benutzt. */
    val translator: ArticleTranslator by lazy {
        val languages = repository.builtIn.map { it.language }.toSet() - "de" - ArticleTranslator.UNKNOWN_LANGUAGE
        ArticleTranslator(dao, MozillaLanguagePack(this), languages)
    }
}
