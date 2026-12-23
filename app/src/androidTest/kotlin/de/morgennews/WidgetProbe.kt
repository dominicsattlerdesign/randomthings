package de.morgennews

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.view.Gravity
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import de.morgennews.core.Keyword
import de.morgennews.core.Section
import de.morgennews.data.Article
import de.morgennews.data.ArticleSection
import de.morgennews.data.FeedState
import de.morgennews.data.NewsDatabase
import de.morgennews.morning.Morning
import de.morgennews.widget.NewsWidget
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/** Bindet das Widget über Androids Widget-Dienst ein, wie es ein Startbildschirm tut, und bedient es. Legt Testmeldungen in die Datenbank. */
@RunWith(AndroidJUnit4::class)
class WidgetProbe {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as MorgenNewsApp
    private val display = Display()
    private fun log(text: String) = android.util.Log.i("WidgetProbe", text)

    @Test fun bedienen() {
        val now = System.currentTimeMillis()
        fun article(id: String, title: String, source: String, hours: Int = 0) =
            Article(id, "https://a.de/$id", title, null, null, null, null, source, "https://a.de", "de", null, now - hours * 3_600_000L)
        val database = NewsDatabase.open(app)
        runBlocking {
            database.dao().store(
                listOf(article("gut", "Seltene Wale kehren zurück", "Good News Magazin"), article("land", "Bundestag beschließt Wahlrecht", "Deutschlandfunk"), article("nba", "Celtics gewinnen 109:108", "ESPN", hours = 20)),
                listOf(ArticleSection("gut", Section.GOOD_NEWS.id), ArticleSection("land", Section.DEUTSCHLAND.id), ArticleSection("nba", Section.NBA.id)),
            )
            database.dao().put(FeedState("https://a.de", lastAttempt = now, lastSuccess = now))
            app.settings.setWelcomed()
        }
        database.close()
        instrumentation.uiAutomation.executeShellCommand("appwidget grantbind --package ${app.packageName} --user 0").close()
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        display.find("Bundestag beschließt")
        lateinit var activity: Activity
        instrumentation.runOnMainSync { activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).single() }
        val manager = AppWidgetManager.getInstance(app)
        val provider = ComponentName(app, NewsWidget::class.java)
        val host = AppWidgetHost(app, 1)
        val id = host.allocateAppWidgetId()
        val end = System.currentTimeMillis() + 60_000
        while (!manager.bindAppWidgetIdIfAllowed(id, provider)) { check(System.currentTimeMillis() < end) { "Widget nicht erlaubt" }; Thread.sleep(500) }
        val density = app.resources.displayMetrics.density
        instrumentation.runOnMainSync {
            val frame = FrameLayout(activity).apply { setBackgroundColor(Color.GRAY) }
            val view = host.createView(app, id, manager.getAppWidgetInfo(id))
            view.updateAppWidgetSize(null, 320, 260, 320, 260)
            frame.addView(view, FrameLayout.LayoutParams((320 * density).toInt(), (260 * density).toInt(), Gravity.CENTER))
            activity.setContentView(frame)
            host.startListening()
        }
        display.find("Stand: ")
        display.find("Bundestag beschließt")
        display.find("Celtics gewinnen 109:108")
        log("BILD heute"); Thread.sleep(5_000)
        display.click("Good News")
        display.find("Seltene Wale")
        log("BILD gut"); Thread.sleep(5_000)
        display.click("Heute")
        display.find("Bundestag beschließt")
        log("umgeschaltet")
        // Einstellungen gelten auch hier, ohne dass die App offen ist.
        runBlocking { app.settings.setHideResults(true) }
        display.find("Meldung mit möglichem Ergebnis")
        log("BILD verdeckt"); Thread.sleep(5_000)
        // Eine verdeckte Meldung öffnet nur die Sparte in der App.
        display.click("NBA: Meldung mit möglichem Ergebnis")
        val opened = System.currentTimeMillis() + 60_000
        while (activity.intentSection() != Section.NBA.id) { check(System.currentTimeMillis() < opened) { "Die App ging nicht auf" }; Thread.sleep(500) }
        runBlocking { app.settings.setKeyword(Keyword("wahlrecht"), false); app.morning.updateWidget() }
        display.waitGone("Bundestag beschließt")
        log("fertig")
        host.deleteAppWidgetId(id)
    }

    /** `singleTop`: Der Tipp kommt bei der schon offenen Seite an. */
    private fun Activity.intentSection() = intent.getStringExtra(Morning.OPENS)
}
