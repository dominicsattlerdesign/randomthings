package de.morgennews.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
import android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
import android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
import android.provider.Settings.EXTRA_APP_PACKAGE
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.morgennews.core.MorningSettings
import java.time.LocalTime

/** Was Android der App gerade erlaubt, und wie man danach fragt. */
class Permissions(val notifications: Boolean, val nightWork: Boolean, val askNotifications: () -> Unit, val askNightWork: () -> Unit)

@Composable
fun rememberPermissions(): Permissions {
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun notifications() = NotificationManagerCompat.from(context).areNotificationsEnabled()
    fun nightWork() = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
    var allowed by remember { mutableStateOf(notifications()) }
    var night by remember { mutableStateOf(nightWork()) }
    var refused by rememberSaveable { mutableStateOf(false) }
    // Die Erlaubnis kann sich auch in den Einstellungen des Handys geändert haben.
    LifecycleResumeEffect(Unit) {
        allowed = notifications(); night = nightWork()
        onPauseOrDispose { }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = notifications()
        refused = !allowed
    }
    return Permissions(
        allowed, night,
        askNotifications = {
            // Nach zweimaligem Nein fragt Android nicht mehr. Dann geht es nur über die Einstellungen des Handys.
            val blocked = refused && activity?.canAskAgain() == false
            if (Build.VERSION.SDK_INT >= 33 && !blocked) request.launch(Manifest.permission.POST_NOTIFICATIONS)
            else context.open(Intent(ACTION_APP_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, context.packageName))
        },
        askNightWork = {
            @SuppressLint("BatteryLife")
            val direct = Intent(ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
            if (!context.open(direct)) context.open(Intent(ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        },
    )
}

private fun Activity.canAskAgain() = Build.VERSION.SDK_INT >= 33 && ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.POST_NOTIFICATIONS)

private fun Context.open(intent: Intent): Boolean = try { startActivity(intent); true } catch (_: ActivityNotFoundException) { false }

/** Beim ersten Start: wofür die App zwei Erlaubnisse braucht. */
@Composable
fun MorningSetup(permissions: Permissions = rememberPermissions(), onDone: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Guten Morgen!", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Jeden Morgen um 6:30 Uhr meldet sich die App mit den wichtigsten Schlagzeilen. Die Uhrzeit änderst du in den Einstellungen. Damit das klappt, braucht sie zwei Erlaubnisse.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Permission(
                "1. Benachrichtigungen", "Ohne diese Erlaubnis darf die App dir morgens nichts anzeigen. Es kommt nur eine Benachrichtigung am Tag.",
                permissions.notifications, permissions.askNotifications,
            )
            Permission(
                "2. Nachts arbeiten", "Liegt das Handy nachts still, legt Android die Apps schlafen. Mit dieser Erlaubnis darf die App kurz aufwachen und vor dem Aufstehen neue Meldungen laden. " +
                    "Android fragt dabei nach der „Akkuoptimierung“. Die App arbeitet nur einmal am Morgen für wenige Minuten.",
                permissions.nightWork, permissions.askNightWork,
            )
            Text("Beides kannst du später in den Einstellungen nachholen.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val ready = permissions.notifications && permissions.nightWork
            if (ready) Button(onDone, Modifier.fillMaxWidth()) { Text("Los geht’s") } else OutlinedButton(onDone, Modifier.fillMaxWidth()) { Text("Weiter zu den Nachrichten") }
        }
    }
}

@Composable
private fun Permission(title: String, reason: String, granted: Boolean, ask: () -> Unit) {
    Column(Modifier.padding(top = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(reason, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium)
        if (granted) Text("✓ Erlaubt", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        else Button(ask) { Text("Erlauben") }
    }
}

/** Der Abschnitt „Am Morgen“ in den Einstellungen. */
@Composable
fun MorningOptions(viewModel: NewsViewModel, plan: MorningSettings, goodNewsHidden: Boolean) {
    val deliveries by viewModel.deliveries.collectAsStateWithLifecycle()
    val permissions = rememberPermissions()
    SwitchRow("Benachrichtigung", "Rund 45 Minuten vorher holt die App neue Meldungen.", plan.enabled) { viewModel.setMorning(plan.copy(enabled = it)) }
    if (!plan.enabled) return
    TimeRow("Montag bis Freitag", plan.weekday) { viewModel.setMorning(plan.copy(weekday = it)) }
    TimeRow("Samstag und Sonntag", plan.weekend) { viewModel.setMorning(plan.copy(weekend = it)) }
    if (goodNewsHidden) Text("„Nur Good News am Morgen“ gibt es, sobald die Sparte wieder eingeblendet ist.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    else SwitchRow("Nur Good News am Morgen", "Die Benachrichtigung enthält nur gute Nachrichten und öffnet „Only Good News“.", plan.onlyGoodNews) { viewModel.setMorning(plan.copy(onlyGoodNews = it)) }
    if (!permissions.notifications) Missing("Benachrichtigungen sind nicht erlaubt. Morgens kann die App nichts anzeigen.", permissions.askNotifications)
    if (!permissions.nightWork) Missing("Die App darf nachts nicht frei arbeiten. Die Meldungen am Morgen können älter sein.", permissions.askNightWork)
    if (permissions.notifications) TextButton(viewModel::tryNotification, Modifier.padding(horizontal = 4.dp)) { Text("Benachrichtigung jetzt ausprobieren") }
    if (deliveries.isNotEmpty()) Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Zuletzt gekommen", fontWeight = FontWeight.SemiBold)
        for (d in deliveries) Text("${Formats.moment(d.shown)} · geplant ${Formats.clock(d.planned)}", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Missing(text: String, ask: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        TextButton(ask) { Text("Erlauben") }
    }
}

@Composable
fun SwitchRow(title: String, explanation: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, onCheckedChange = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeRow(title: String, time: LocalTime, onChange: (LocalTime) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { choosing = true }.padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text("${Formats.clock(time)} Uhr", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
    }
    if (choosing) {
        val state = rememberTimePickerState(time.hour, time.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(title) }, text = { TimeInput(state) },
            confirmButton = { TextButton(onClick = { choosing = false; onChange(LocalTime.of(state.hour, state.minute)) }) { Text("Übernehmen") } },
            dismissButton = { TextButton(onClick = { choosing = false }) { Text("Abbrechen") } },
        )
    }
}
