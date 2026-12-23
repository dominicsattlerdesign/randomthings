package de.morgennews.weather

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import de.morgennews.core.DayWeather
import de.morgennews.data.FeedClient
import de.morgennews.data.FetchResult
import de.morgennews.data.NewsDao
import de.morgennews.data.Snapshot
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Woran es liegt, wenn kein Wetter da ist. */
enum class WeatherProblem { LOCATION_OFF, NO_LOCATION, NO_CONNECTION }

data class WeatherReport(val day: DayWeather, val updated: Long)

/** Fragt nur den ungefähren Standort ab und nur, solange die App offen ist. */
class WeatherStation(private val context: Context, private val dao: NewsDao, private val client: FeedClient, private val clock: Clock = Clock.systemDefaultZone(), 
    private val service: String = DayWeather.SERVICE, private val locate: (suspend () -> Location?)? = null) {
    private val manager = context.getSystemService(LocationManager::class.java)

    /** Ein Stand von gestern wird nicht gezeigt. */
    val report: Flow<WeatherReport?> = dao.snapshot(KEY).map { stored -> stored?.let { s -> DayWeather.decode(s.text)?.let { WeatherReport(it, s.fetchedAt) } }?.takeIf { it.day.date == LocalDate.now(clock) } }

    fun permitted() = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** @return `null`, wenn alles geklappt hat oder der letzte Stand noch frisch ist */
    suspend fun refresh(force: Boolean = false): WeatherProblem? {
        val old = report.first()
        if (!force && old != null && clock.millis() - old.updated in 0..FRESH_MILLIS) return null
        if (locate == null && !LocationManagerCompat.isLocationEnabled(manager)) return WeatherProblem.LOCATION_OFF
        val here = (locate ?: ::location)() ?: return WeatherProblem.NO_LOCATION
        val answer = try {
            client.fetch(DayWeather.url(here.latitude, here.longitude, service), accept = FeedClient.DATA) as? FetchResult.Loaded
        } catch (_: IOException) { null }
        val day = answer?.let { DayWeather.parse(it.body.toString(Charsets.UTF_8)) } ?: return WeatherProblem.NO_CONNECTION
        dao.put(Snapshot(KEY, day.encode(), clock.millis()))
        return null
    }

    suspend fun forget() = dao.dropSnapshot(KEY)

    /** Fürs Wetter genügt ein Standort aus der letzten Stunde. Nur sonst wird neu bestimmt. */
    @SuppressLint("MissingPermission") // Aufgerufen wird nur nach [permitted].
    private suspend fun location(): Location? {
        if (!permitted()) return null
        val providers = listOfNotNull(if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null, LocationManager.NETWORK_PROVIDER).filter { it in manager.allProviders && manager.isProviderEnabled(it) }
        val known = (providers + LocationManager.PASSIVE_PROVIDER).mapNotNull { try { manager.getLastKnownLocation(it) } catch (_: SecurityException) { null } }.maxByOrNull { it.time }
        if (known != null && System.currentTimeMillis() - known.time < 60 * 60 * 1000L) return known
        for (provider in providers) withTimeoutOrNull(15_000) { current(provider) }?.let { return it }
        return known
    }

    @SuppressLint("MissingPermission")
    private suspend fun current(provider: String): Location? = suspendCancellableCoroutine { continuation ->
        val cancel = CancellationSignal()
        continuation.invokeOnCancellation { cancel.cancel() }
        try {
            LocationManagerCompat.getCurrentLocation(manager, provider, cancel, ContextCompat.getMainExecutor(context)) { if (continuation.isActive) continuation.resume(it) }
        } catch (_: SecurityException) {
            // Die Erlaubnis kann jederzeit entzogen werden.
            if (continuation.isActive) continuation.resume(null)
        }
    }

    private companion object {
        const val KEY = "wetter"
        const val FRESH_MILLIS = 30 * 60 * 1000L
    }
}
