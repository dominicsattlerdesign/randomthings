package de.morgennews

import android.app.Application
import coil3.SingletonImageLoader
import de.morgennews.core.NbaBoard
import de.morgennews.data.ArticleReader
import de.morgennews.data.FeedClient
import de.morgennews.data.NewsDatabase
import de.morgennews.data.NewsRepository
import de.morgennews.data.Settings
import de.morgennews.morning.Morning
import de.morgennews.translation.ArticleTranslator
import de.morgennews.translation.MozillaLanguagePack
import de.morgennews.weather.WeatherStation
import de.morgennews.widget.NewsWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MorgenNewsApp : Application(), SingletonImageLoader.Factory by Pictures {
    val crashReport by lazy { CrashReport(this) }

    /** Für Arbeiten, die das Verlassen einer Seite überdauern sollen. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        crashReport.install()
        // Stellt die Wecker bei jedem Start der App und sobald sich eine Uhrzeit ändert.
        scope.launch { settings.morning.collect(morning::schedule) }
        // Zeichnet die Widgets neu, sobald sich ihr Inhalt oder eine passende Einstellung ändert.
        scope.launch { settings.widget.collect { NewsWidget.draw(this@MorgenNewsApp) } }
    }

    private val dao by lazy { NewsDatabase.open(this).dao() }
    private val client by lazy { FeedClient() }
    val settings by lazy { Settings(this) }
    val reader by lazy { ArticleReader(dao, client, translator) }
    val weather by lazy { WeatherStation(this, dao, client) }
    val repository: NewsRepository by lazy { NewsRepository(dao, client, selection = settings.selection, nbaService = NbaBoard.SERVICE) }

    val morning: Morning by lazy { Morning(this, repository, translator, settings) }

    /** Hier wird festgelegt, welches Übersetzungsprogramm die App benutzt. */
    val translator: ArticleTranslator by lazy {
        val languages = repository.builtIn.map { it.language }.toSet() - "de" - ArticleTranslator.UNKNOWN_LANGUAGE
        ArticleTranslator(dao, MozillaLanguagePack(this), languages)
    }
}
