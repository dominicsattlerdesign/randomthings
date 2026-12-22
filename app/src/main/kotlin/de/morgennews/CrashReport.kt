package de.morgennews

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.webkit.WebView
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Hebt den letzten Absturz nur auf dem Gerät auf. Verschickt wird nichts, außer der Nutzer teilt den Bericht selbst. */
class CrashReport(private val context: Context) {
    private val file = File(context.noBackupFilesDir, "absturz.txt")
    private val seen = File(context.noBackupFilesDir, "absturz-gesehen.txt")

    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { record(error) }
            previous?.uncaughtException(thread, error)
        }
    }

    fun record(error: Throwable) = file.writeText("${time(System.currentTimeMillis())}\n${error.stackTraceToString().take(12_000)}")

    /** Bericht über einen noch nicht ausgeblendeten Absturz, sonst `null`. */
    fun read(): String? {
        val parts = listOfNotNull(file.takeIf { it.exists() }?.readText(), if (Build.VERSION.SDK_INT >= 30) lastExit() else null)
        if (parts.isEmpty()) return null
        val webView = WebView.getCurrentWebViewPackage()?.versionName ?: "fehlt"
        val app = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        return "Morgen-News $app, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}, WebView $webView\n\n" + parts.joinToString("\n\n")
    }

    fun dismiss() {
        file.delete()
        seen.writeText(System.currentTimeMillis().toString())
    }

    /** Auch Abstürze ohne Kotlin-Fehler, etwa wegen Speichermangel, merkt sich Android ab Version 11. */
    @androidx.annotation.RequiresApi(30)
    private fun lastExit(): String? {
        val after = seen.takeIf { it.exists() }?.readText()?.toLongOrNull() ?: 0
        val exit = context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 10)
            .firstOrNull { it.timestamp > after && it.processName == context.packageName && it.reason in REASONS } ?: return null
        return "${time(exit.timestamp)} · ${REASONS[exit.reason]} · ${exit.description.orEmpty()} · ${exit.rss / 1024} MB"
    }

    private fun time(millis: Long) = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss").format(Instant.ofEpochMilli(millis).atZone(ZoneId.of("Europe/Berlin")))

    private companion object {
        val REASONS = mapOf(
            ApplicationExitInfo.REASON_CRASH to "Fehler in der App",
            ApplicationExitInfo.REASON_CRASH_NATIVE to "Fehler im Browserteil",
            ApplicationExitInfo.REASON_ANR to "App hat nicht mehr reagiert",
            ApplicationExitInfo.REASON_LOW_MEMORY to "Zu wenig Arbeitsspeicher",
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE to "Zu hoher Verbrauch",
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE to "Start fehlgeschlagen",
        )
    }
}
