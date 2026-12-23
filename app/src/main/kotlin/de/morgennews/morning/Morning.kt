package de.morgennews.morning

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import de.morgennews.MainActivity
import de.morgennews.Pictures
import de.morgennews.R
import de.morgennews.core.Briefing
import de.morgennews.core.MorningPlan
import de.morgennews.core.MorningSettings
import de.morgennews.core.Section
import de.morgennews.core.WidgetContent
import de.morgennews.data.NewsRepository
import de.morgennews.data.Settings
import de.morgennews.data.ShownEdition
import de.morgennews.data.pictures
import de.morgennews.translation.ArticleTranslator
import de.morgennews.translation.PackState
import de.morgennews.ui.Formats
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Bereitet die Ausgabe vor und meldet sie zur eingestellten Uhrzeit.
 *
 * Zwei exakte Wecker holen das Gerät auch aus dem Ruhemodus: einer für den Abruf, einer für die Benachrichtigung. Beide hängen nicht
 * voneinander ab. Misslingt der Abruf, kommt die Benachrichtigung trotzdem und nennt das Alter der Ausgabe.
 */
class Morning(
    private val context: Context,
    private val repository: NewsRepository,
    private val translator: ArticleTranslator,
    private val settings: Settings,
    private val clock: Clock = Clock.systemUTC(),
    private val readingMillis: Long = READING_MILLIS,
    private val startFetch: suspend () -> Unit = { FetchWorker.start(context) },
) {
    private val showing = Mutex()
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /** Stellt beide Wecker neu. Vorhandene werden ersetzt. */
    suspend fun schedule(plan: MorningSettings) {
        if (!plan.enabled) {
            alarms.cancel(alarm(ALARM_FETCH, null))
            alarms.cancel(alarm(ALARM_SHOW, null))
            return
        }
        val now = clock.instant()
        val show = MorningPlan.next(now, plan)
        wakeAt(show, alarm(ALARM_SHOW, show))
        val fetch = show - MorningPlan.LEAD
        if (fetch > now) wakeAt(fetch, alarm(ALARM_FETCH, null))
        else {
            // Es ist Zeit für den Abruf, oder er wurde verpasst. War gerade erst einer, überspringt fetch() ihn und bereitet nur vor.
            alarms.cancel(alarm(ALARM_FETCH, null))
            startFetch()
        }
    }

    private fun wakeAt(time: Instant, intent: PendingIntent) {
        val exact = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
        if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time.toEpochMilli(), intent)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time.toEpochMilli(), intent)
    }

    private fun alarm(action: String, planned: Instant?): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, MorningReceiver::class.java).setAction(action).putExtra(PLANNED, planned?.toEpochMilli() ?: 0),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private suspend fun lastSuccess(): Long? = repository.feedStates.first().mapNotNull { it.lastSuccess }.maxOrNull()
    /** Liegt der letzte Abruf scheinbar in der Zukunft, war die Uhr verstellt. Dann gilt er nicht. */
    private suspend fun isFresh(age: Duration): Boolean = (lastSuccess() ?: 0) in clock.millis() - age.toMillis()..clock.millis()

    /** Abrufen, übersetzen und Bilder holen. @return `false`, wenn keine Quelle erreichbar war */
    suspend fun fetch(): Boolean {
        if (!isFresh(RECENT) && repository.refresh().succeeded == 0) return false
        // Schon vor dem Übersetzen, falls die Zeit nicht für alles reicht.
        prepare(repository.edition().first())
        coroutineScope {
            val translation = launch { translator.translatePending() }
            // Ohne Sprachpakete würde das Übersetzen hier endlos auf WLAN warten.
            val watch = launch { translator.pack.state.first { it is PackState.WaitingForWifi }; translation.cancel() }
            translation.join()
            watch.cancel()
        }
        val shown = repository.edition().first()
        prepare(shown)
        Pictures.load(context, shown.pictures(), settings.look.first().pictures)
        return true
    }

    private suspend fun prepare(shown: ShownEdition) {
        val good = settings.morning.first().onlyGoodNews
        val hide = settings.hideResults.first()
        settings.prepare(Briefing.of(shown.edition, good, hide), good, hide)
        settings.setWidget(WidgetContent.of(shown.edition, lastSuccess() ?: clock.millis()))
    }

    /** Legt dem Widget die aktuelle Ausgabe bereit, sofern je etwas geladen wurde. */
    suspend fun updateWidget() {
        val updated = lastSuccess() ?: return
        settings.setWidget(WidgetContent.of(repository.edition().first().edition, updated))
    }

    /**
     * Versucht den misslungenen Abruf später noch einmal. WorkManagers eigene Wiederholung würde im Ruhemodus liegen bleiben,
     * ein Wecker nicht. Android erlaubt im Ruhemodus etwa alle neun Minuten einen.
     */
    suspend fun retryLater() {
        val plan = settings.morning.first()
        val now = clock.instant()
        val again = now + RETRY
        if (plan.enabled && again < MorningPlan.next(now, plan) && MorningPlan.next(now, plan) - MorningPlan.LEAD <= now) wakeAt(again, alarm(ALARM_FETCH, null))
    }

    /**
     * Holt eine Benachrichtigung nach, die fällig war, während das Gerät aus war.
     * @param viaFetch erst den Abruf starten, der am Ende selbst wieder hier anruft. So gibt es frische Meldungen, und der Empfänger
     * nach einem Neustart ist schnell fertig. Android bricht ihn sonst ab.
     */
    suspend fun catchUp(viaFetch: Boolean) {
        val lastShown = settings.deliveries.first().maxOfOrNull { it.shown }?.let(Instant::ofEpochMilli)
        val missed = MorningPlan.missed(clock.instant(), settings.morning.first(), lastShown) ?: return
        if (viaFetch) startFetch() else show(missed, maxOf(readingMillis, 120_000))
    }

    /**
     * @param planned `null` bei einer Probe
     * @param patience So lange darf das Zusammenstellen dauern. Der Wecker lässt weniger Zeit als der Hintergrundauftrag.
     */
    suspend fun show(planned: Instant?, patience: Long = readingMillis): Unit = showing.withLock {
        val plan = settings.morning.first()
        if (planned != null) {
            if (!plan.enabled) return
            // Wecker und Abruf können im selben Moment fertig sein.
            if (settings.deliveries.first().any { it.planned == planned.toEpochMilli() }) return
        }
        val hide = settings.hideResults.first()
        // Rechnet das Gerät zu langsam, gilt der Text, den der Abruf bereitgelegt hat.
        val briefing = withTimeoutOrNull(patience) { Briefing.of(repository.edition().first().edition, plan.onlyGoodNews, hide) }
            ?: settings.prepared(plan.onlyGoodNews, hide)
            ?: Briefing("Guten Morgen!", emptyList(), null, if (plan.onlyGoodNews) Section.GOOD_NEWS else Section.HEUTE)
        val posted = post(briefing, lastSuccess())
        if (posted && planned != null) settings.addDelivery(planned.toEpochMilli(), clock.millis())
    }

    private fun post(briefing: Briefing, updated: Long?): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Morgenausgabe", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Einmal am Tag zur eingestellten Uhrzeit" },
        )
        if (!manager.areNotificationsEnabled()) return false
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).putExtra(OPENS, briefing.opens.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val good = briefing.opens == Section.GOOD_NEWS
        val list = NotificationCompat.InboxStyle().setBigContentTitle(if (good) "Deine Good News" else "Das Wichtigste heute")
        briefing.headlines.forEach { list.addLine(it) }
        briefing.goodNews?.let { list.addLine("☀ $it") }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_news)
            .setColor(context.getColor(R.color.notification))
            .setContentTitle(briefing.title)
            .setContentText(briefing.headlines.getOrNull(1) ?: if (good) "Deine Good News" else "Deine Morgenausgabe")
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setContentIntent(open)
            .setAutoCancel(true)
        if (briefing.headlines.isNotEmpty()) notification.setStyle(list)
        if (updated == null || updated < clock.millis() - STALE.toMillis()) {
            notification.setSubText(updated?.let { "Stand: ${Formats.moment(it, clock.instant())}" } ?: "Noch nichts geladen")
        }
        manager.notify(ID, notification.build())
        return true
    }

    companion object {
        const val ALARM_FETCH = "de.morgennews.ABRUF"
        const val ALARM_SHOW = "de.morgennews.MORGENAUSGABE"
        const val PLANNED = "geplant"
        /** Die Sparte, die beim Antippen aufgeht. */
        const val OPENS = "sparte"
        const val ID = 1
        private const val CHANNEL = "morgenausgabe"
        private const val READING_MILLIS = 15_000L
        private val RECENT = Duration.ofMinutes(20)
        private val RETRY = Duration.ofMinutes(10)
        private val STALE = Duration.ofHours(3)
    }
}
