package de.morgennews.morning

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.morgennews.MorgenNewsApp
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Reagiert auf die beiden Wecker und stellt sie neu, wenn Android sie verworfen hat: nach Neustart, Update oder geänderter Uhrzeit. */
class MorningReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as MorgenNewsApp
        val planned = intent.getLongExtra(Morning.PLANNED, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli) ?: Instant.now()
        val result = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                withTimeoutOrNull(55_000) {
                    when (intent.action) {
                        Morning.ALARM_FETCH -> Unit // schedule() startet den Abruf, weil es Zeit dafür ist.
                        Morning.ALARM_SHOW -> app.morning.show(planned)
                        else -> app.morning.catchUp(viaFetch = true)
                    }
                    app.morning.schedule(app.settings.morning.first())
                }
            } finally {
                result.finish()
            }
        }
    }
}
