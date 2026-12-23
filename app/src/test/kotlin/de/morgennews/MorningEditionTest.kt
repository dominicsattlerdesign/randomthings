package de.morgennews

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.morgennews.core.MorningSettings
import de.morgennews.core.Section
import de.morgennews.data.Article
import de.morgennews.data.ArticleSection
import de.morgennews.data.FeedClient
import de.morgennews.data.FeedState
import de.morgennews.data.NewsDatabase
import de.morgennews.data.NewsRepository
import de.morgennews.data.Settings
import de.morgennews.morning.Morning
import de.morgennews.translation.ArticleTranslator
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Läuft ohne die echte App-Klasse, damit nur diese Wecker gestellt sind. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MorningEditionTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val settings = Settings(PreferenceDataStoreFactory.create { File.createTempFile("einstellungen", ".preferences_pb").apply { delete() } })
    private val db = Room.inMemoryDatabaseBuilder(context, NewsDatabase::class.java).build()
    private val alarms = shadowOf(context.getSystemService(Context.ALARM_SERVICE) as AlarmManager)
    private val notifications = shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
    private var fetches = 0

    private fun at(now: String, readingMillis: Long = 10_000) = Clock.fixed(Instant.parse(now), ZoneOffset.UTC).let { clock ->
        Morning(context, NewsRepository(db.dao(), FeedClient(), emptyList(), clock), ArticleTranslator(db.dao(), FakeLanguagePack(), setOf("en")), settings, clock, readingMillis) { fetches++ }
    }

    private fun planned() = alarms.scheduledAlarms.map { Instant.ofEpochMilli(it.triggerAtMs).toString() }.sorted()
    private fun shown(): Notification? = notifications.getNotification(Morning.ID)
    private fun text(key: String) = shown()!!.extras.getCharSequence(key)?.toString()

    @Before fun setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(context.getSystemService(Context.ALARM_SERVICE) as AlarmManager)
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @After fun tearDown() = db.close()

    private fun seed(updated: String) = runBlocking {
        val now = Instant.parse(updated).toEpochMilli()
        db.dao().store(
            listOf(Article("n", "https://a.de/n", "Lakers gewinnen gegen Pacers", null, null, null, null, "ESPN", "https://a.de", "de", null, now), Article("d", "https://a.de/d", "Bundestag beschließt Gesetz", null, null, null, null, "Q", "https://a.de", "de", null, now)),
            listOf(ArticleSection("n", "nba"), ArticleSection("d", "deutschland")),
        )
        db.dao().put(FeedState("https://a.de", lastAttempt = now, lastSuccess = now))
    }

    @Test fun `Abruf 45 Minuten vor der Benachrichtigung, beides als exakter Wecker im Ruhemodus`() = runBlocking {
        at("2026-12-23T20:00:00Z").schedule(MorningSettings())
        assertEquals(listOf("2026-12-24T04:45:00Z", "2026-12-24T05:30:00Z"), planned())
        assertEquals(listOf(true, true), alarms.scheduledAlarms.map { it.isAllowWhileIdle })
        assertEquals(0, fetches)
        at("2026-12-23T20:00:00Z").schedule(MorningSettings(weekday = LocalTime.of(7, 0)))
        assertEquals(listOf("2026-12-24T05:15:00Z", "2026-12-24T06:00:00Z"), planned())
        at("2026-12-23T20:00:00Z").schedule(MorningSettings(enabled = false))
        assertEquals(emptyList<String>(), planned())
    }

    @Test fun `ist die Zeit für den Abruf schon vorbei, startet er sofort`() = runBlocking {
        at("2026-12-24T05:00:00Z").schedule(MorningSettings())
        assertEquals(listOf("2026-12-24T05:30:00Z"), planned())
        assertEquals(1, fetches)
    }

    @Test fun `misslingt der Abruf, folgt der nächste Versuch nach zehn Minuten, aber nicht nach der Benachrichtigung`() = runBlocking {
        at("2026-12-24T04:46:00Z").retryLater()
        assertEquals(listOf("2026-12-24T04:56:00Z"), planned())
        at("2026-12-24T04:56:00Z").retryLater()
        assertEquals(listOf("2026-12-24T05:06:00Z"), planned())
        at("2026-12-24T05:26:00Z").retryLater()
        assertEquals(listOf("2026-12-24T05:06:00Z"), planned())
    }

    @Test fun `die Benachrichtigung zeigt Schlagzeilen, kommt je Termin nur einmal und nennt das Alter`() = runBlocking {
        seed("2026-12-23T04:46:00Z")
        val due = Instant.parse("2026-12-23T05:30:00Z")
        at("2026-12-23T05:30:02Z").show(due)
        val lines = shown()!!.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)!!.map { it.toString() }
        assertEquals(setOf("Lakers gewinnen gegen Pacers", "Bundestag beschließt Gesetz"), lines.toSet())
        assertEquals(lines.first(), text(Notification.EXTRA_TITLE))
        assertNull(text(Notification.EXTRA_SUB_TEXT))
        assertEquals(Section.HEUTE.id, shadowOf(shown()!!.contentIntent).savedIntent.getStringExtra(Morning.OPENS))
        assertEquals(listOf(Settings.Delivery(due.toEpochMilli(), due.toEpochMilli() + 2000)), settings.deliveries.first())
        notifications.setNotificationsEnabled(true)
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancelAll()
        at("2026-12-23T05:30:03Z").run { show(due); catchUp(viaFetch = false) }
        assertNull(shown())
        at("2026-12-24T05:30:00Z").show(Instant.parse("2026-12-24T05:30:00Z"))
        assertEquals("Stand: gestern, 05:46", text(Notification.EXTRA_SUB_TEXT))
    }

    @Test fun `rechnet das Gerät zu langsam, gilt der vorbereitete Text, aber nur bei gleichen Einstellungen`() = runBlocking {
        seed("2026-12-23T04:46:00Z")
        assertEquals(true, at("2026-12-23T04:47:00Z").fetch())
        at("2026-12-23T05:30:00Z", readingMillis = 0).show(null)
        assertEquals(2, shown()!!.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)!!.size)
        settings.setHideResults(true)
        at("2026-12-23T05:30:00Z", readingMillis = 0).show(null)
        assertEquals("Guten Morgen!", text(Notification.EXTRA_TITLE))
    }

    @Test fun `verborgene Ergebnisse und nur Good News gelten auch hier`() = runBlocking {
        seed("2026-12-23T04:46:00Z")
        settings.setHideResults(true)
        at("2026-12-23T05:30:00Z").show(null)
        assertEquals(false, shown()!!.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)!!.any { "gewinnen" in it })
        settings.setMorning(MorningSettings(onlyGoodNews = true))
        at("2026-12-23T05:30:00Z").show(null)
        assertEquals("Guten Morgen!", text(Notification.EXTRA_TITLE))
        assertEquals(Section.GOOD_NEWS.id, shadowOf(shown()!!.contentIntent).savedIntent.getStringExtra(Morning.OPENS))
        assertEquals(emptyList<Settings.Delivery>(), settings.deliveries.first())
    }

    @Test fun `nach einem Neustart wird erst neu geladen und dann nachgeholt`() = runBlocking {
        seed("2026-12-22T04:46:00Z")
        val late = at("2026-12-23T06:10:00Z")
        late.catchUp(viaFetch = true)
        assertEquals(1, fetches)
        assertNull(shown())
        late.catchUp(viaFetch = false)
        assertEquals("Stand: gestern, 05:46", text(Notification.EXTRA_SUB_TEXT))
    }

    @Test fun `ohne Erlaubnis wird nichts als gezeigt vermerkt`() = runBlocking {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        at("2026-12-23T05:30:00Z").show(Instant.parse("2026-12-23T05:30:00Z"))
        assertNull(shown())
        assertEquals(emptyList<Settings.Delivery>(), settings.deliveries.first())
    }
}
