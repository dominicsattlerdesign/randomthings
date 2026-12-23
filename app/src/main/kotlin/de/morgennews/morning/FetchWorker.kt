package de.morgennews.morning

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import de.morgennews.MorgenNewsApp
import de.morgennews.R
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Der Abruf vor der Benachrichtigung. Er ist dringend, damit Android ihn auch im Ruhemodus ans Netz lässt. */
class FetchWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val morning = (applicationContext as MorgenNewsApp).morning
        val loaded = coroutineScope {
            // Eine verpasste Benachrichtigung soll nicht auf ein langsames Netz warten.
            val overdue = launch { delay(90_000); morning.catchUp(viaFetch = false) }
            morning.fetch().also { overdue.cancel() }
        }
        morning.catchUp(viaFetch = false)
        if (!loaded) morning.retryLater()
        return if (loaded) Result.success() else Result.failure()
    }

    /** Vor Android 12 verlangt ein dringender Abruf eine sichtbare, stille Meldung. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        NotificationManagerCompat.from(applicationContext).createNotificationChannel(NotificationChannel(CHANNEL, "Abruf im Hintergrund", NotificationManager.IMPORTANCE_MIN))
        return ForegroundInfo(
            2, NotificationCompat.Builder(applicationContext, CHANNEL).setSmallIcon(R.drawable.ic_news).setContentTitle("Die Morgenausgabe wird vorbereitet").setSilent(true).build(),
        )
    }

    companion object {
        private const val CHANNEL = "abruf"
        private const val NAME = "abruf"
        private const val MINUTE = 60_000L

        private val starting = Mutex()
        private var lastStart = -MINUTE

        suspend fun start(context: Context) = starting.withLock {
            // Weckt der Wecker die App, melden sich App-Start und Wecker zugleich.
            val now = SystemClock.elapsedRealtime()
            if (now - lastStart < MINUTE) return@withLock
            val manager = WorkManager.getInstance(context)
            // Ein laufender Abruf soll weitermachen. Einer, der nur wartet, hat womöglich nachts keine Chance bekommen und macht Platz.
            if (manager.getWorkInfosForUniqueWorkFlow(NAME).first().any { it.state == WorkInfo.State.RUNNING }) return@withLock
            lastStart = now
            val request = OneTimeWorkRequestBuilder<FetchWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            manager.enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
