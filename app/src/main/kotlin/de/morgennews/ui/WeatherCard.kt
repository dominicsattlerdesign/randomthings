package de.morgennews.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.morgennews.core.DayWeather
import de.morgennews.weather.WeatherProblem
import de.morgennews.weather.WeatherReport
import java.time.LocalTime

/** Was die Startseite zum Wetter zeigt. */
sealed interface WeatherView {
    data object Hidden : WeatherView
    /** Der Nutzer wurde noch nicht gefragt. */
    data object Ask : WeatherView
    data object NotPermitted : WeatherView
    data object Loading : WeatherView
    data class Problem(val problem: WeatherProblem) : WeatherView
    data class Shown(val report: WeatherReport) : WeatherView
}

@Composable
fun WeatherCard(viewModel: NewsViewModel) {
    val view by viewModel.weather.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Nach wiederholtem Ablehnen fragt Android nicht mehr. Dann hilft nur der Weg über die Einstellungen.
        if (!granted && view == WeatherView.NotPermitted && activity?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION) == false) openAppSettings(activity)
        viewModel.weatherAnswered()
    }
    val ask = { request.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
    when (val v = view) {
        WeatherView.Hidden -> Unit
        WeatherView.Ask -> WeatherText(
            "Wetter für heute", "Dafür braucht die App deinen ungefähren Standort, und nur, während du sie benutzt. Er geht auf etwa zehn Kilometer gerundet an den Wetterdienst Open-Meteo. Die App speichert ihn nicht.",
            "Standort erlauben" to ask, "Nein danke" to { viewModel.setWeather(false) },
        )
        WeatherView.NotPermitted -> WeatherText("Wetter für heute", "Die App darf deinen Standort nicht abfragen.", "Standort erlauben" to ask, "Wetter ausblenden" to { viewModel.setWeather(false) })
        WeatherView.Loading -> WeatherText("Wetter für heute", "Wird geladen …")
        is WeatherView.Problem -> WeatherText(
            "Wetter für heute", when (v.problem) {
                WeatherProblem.LOCATION_OFF -> "Der Standort ist auf deinem Handy ausgeschaltet."
                WeatherProblem.NO_LOCATION -> "Dein Handy kennt den Standort gerade nicht."
                WeatherProblem.NO_CONNECTION -> "Der Wetterdienst ist gerade nicht erreichbar."
            }, "Noch einmal versuchen" to { viewModel.refreshWeather(force = true) },
        )
        is WeatherView.Shown -> PaperCard { Today(v.report) }
    }
}

private fun openAppSettings(activity: Activity) =
    activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))

@Composable
private fun WeatherText(title: String, text: String, vararg actions: Pair<String, () -> Unit>) = PaperCard {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = if (actions.isEmpty()) 14.dp else 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow { for ((label, run) in actions) TextButton(onClick = run) { Text(label) } }
    }
}

@Composable
private fun Today(report: WeatherReport) {
    val day = report.day
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val hour = LocalTime.now().hour
    fun night(at: Int) = at !in 7..19
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(DayWeather.symbol(day.code, night(hour)), Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.headlineMedium)
            Text("${day.now}°", style = MaterialTheme.typography.headlineMedium)
            Column(Modifier.weight(1f)) {
                Text(DayWeather.describe(day.code), style = MaterialTheme.typography.titleMedium)
                Text("Heute ${day.min}° bis ${day.max}° · Regen noch ${day.rainFrom(hour)} %", style = MaterialTheme.typography.bodyMedium, color = quiet)
            }
        }
        val ahead = day.ahead(hour)
        if (ahead.isNotEmpty()) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (h in ahead) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${h.hour} Uhr", style = MaterialTheme.typography.labelSmall, color = quiet)
                Text(DayWeather.symbol(h.code, night(h.hour)), Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium)
                Text("${h.temperature}°", style = MaterialTheme.typography.labelMedium)
            }
        }
        Text("An deinem Ort · Stand ${Formats.clock(report.updated)} · Daten: Open-Meteo.com", style = MaterialTheme.typography.labelSmall, color = quiet)
    }
}
