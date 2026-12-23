package de.morgennews.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.net.toUri
import de.morgennews.MainActivity
import de.morgennews.MorgenNewsApp
import de.morgennews.R
import de.morgennews.core.Headline
import de.morgennews.core.Section
import de.morgennews.data.WidgetState
import de.morgennews.morning.Morning
import de.morgennews.ui.Formats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Drei Schlagzeilen auf dem Startbildschirm. Das Widget ruft selbst nichts ab: Es zeigt, was App und Morgenabruf bereitgelegt haben.
 * Jedes Widget merkt sich, ob es „Das Wichtigste heute“ oder „Only Good News“ zeigt.
 */
class NewsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = work(context) { app ->
        // Nach dem Update der App liegt noch nichts bereit. Kommt die Ausgabe nicht rechtzeitig, steht ein Hinweis da.
        if (app.settings.widget.first().content == null) withTimeoutOrNull(7_000) {
            app.morning.updateWidget()
        }
        draw(app)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = work(context) { draw(it) }

    override fun onDeleted(context: Context, ids: IntArray) = work(context) { it.settings.forgetWidgets(ids.toList()) }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TOGGLE) return super.onReceive(context, intent)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        work(context) { it.settings.toggleWidget(id); draw(it) }
    }

    private fun work(context: Context, run: suspend (MorgenNewsApp) -> Unit) {
        val app = context.applicationContext as MorgenNewsApp
        val result: PendingResult? = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try { run(app) } finally { result?.finish() }
        }
    }

    companion object {
        const val TOGGLE = "de.morgennews.WIDGET_UMSCHALTEN"
        private val ROWS = listOf(Triple(R.id.row1, R.id.label1, R.id.title1), Triple(R.id.row2, R.id.label2, R.id.title2), Triple(R.id.row3, R.id.label3, R.id.title3))
        private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        private val drawing = Mutex()

        /** Zeichnet alle Widgets neu. Immer nur einer zeichnet, und zwar den neuesten Stand. */
        suspend fun draw(app: MorgenNewsApp) = drawing.withLock { draw(app, app.settings.widget.first()) }

        private fun draw(context: Context, state: WidgetState) {
            // Auf Geräten ohne Startbildschirm-Widgets gibt es keinen Manager.
            val manager: AppWidgetManager = AppWidgetManager.getInstance(context) ?: return
            for (id in manager.getAppWidgetIds(ComponentName(context, NewsWidget::class.java))) {
                val options = manager.getAppWidgetOptions(id)
                // Im Querformat ist ein Widget niedriger als im Hochformat.
                val low = views(context, id, state, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT))
                val high = views(context, id, state, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT))
                manager.updateAppWidget(id, RemoteViews(low, high))
            }
        }

        /** @param height verfügbare Höhe in dp, 0 wenn unbekannt */
        fun views(context: Context, id: Int, state: WidgetState, height: Int): RemoteViews {
            val good = id in state.good && !state.goodNewsHidden
            val section = if (good) Section.GOOD_NEWS else Section.HEUTE
            val views = RemoteViews(context.packageName, if (good) R.layout.widget_good else R.layout.widget_today)
            val headlines = state.content?.let { if (good) it.good else it.today }.orEmpty()
            val room = Room.of(if (height > 0) height else 250, state.scale * context.resources.configuration.fontScale, headlines.size)
            ROWS.forEachIndexed { i, (row, label, title) ->
                val headline = headlines.getOrNull(i)?.takeIf { i < room.rows }
                views.setViewVisibility(row, if (headline == null) View.GONE else View.VISIBLE)
                if (headline == null) return@forEachIndexed
                views.setTextViewText(label, headline.label)
                views.setViewVisibility(label, if (room.labels) View.VISIBLE else View.GONE)
                views.setTextViewText(title, headline.title(state.hideResults))
                views.setInt(title, "setMaxLines", room.lines)
                views.setTextViewTextSize(label, TypedValue.COMPLEX_UNIT_SP, 12 * state.scale)
                views.setTextViewTextSize(title, TypedValue.COMPLEX_UNIT_SP, 15 * state.scale)
                views.setOnClickPendingIntent(row, if (headline.opensArticle(state.hideResults)) article(context, headline) else app(context, headline.section))
            }
            views.setViewVisibility(R.id.note, if (headlines.isEmpty()) View.VISIBLE else View.GONE)
            views.setTextViewText(R.id.note, if (state.content == null) "Öffne einmal die App, dann stehen hier deine Schlagzeilen." else if (good) "Bald gibt es wieder etwas Schönes." else "Gerade gibt es keine Schlagzeilen.")
            views.setTextViewText(R.id.stand, state.content?.let { "Stand: ${Formats.stamp(it.updated)}" }.orEmpty())
            views.setViewVisibility(R.id.toggle, if (state.goodNewsHidden) View.GONE else View.VISIBLE)
            val toggle = Intent(context, NewsWidget::class.java).setAction(TOGGLE).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            views.setOnClickPendingIntent(R.id.toggle, PendingIntent.getBroadcast(context, id, toggle, FLAGS))
            views.setContentDescription(R.id.toggle, if (good) "Zu den wichtigsten Schlagzeilen wechseln" else "Zu Only Good News wechseln")
            for (view in listOf(R.id.head, R.id.note)) views.setOnClickPendingIntent(view, app(context, section))
            return views
        }

        private fun app(context: Context, section: Section): PendingIntent = PendingIntent.getActivity(
            // Android unterscheidet Aufträge nicht an den Beigaben, deshalb steht die Sparte auch in der Aktion.
            context, 0, Intent(context, MainActivity::class.java).setAction("de.morgennews.OEFFNEN_${section.id}").putExtra(Morning.OPENS, section.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), FLAGS,
        )

        private fun article(context: Context, headline: Headline): PendingIntent = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).setAction("de.morgennews.LESEN").setData(headline.link.toUri()).putExtra(MainActivity.ARTICLE, headline.link)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), FLAGS,
        )
    }

    /** Was in die Höhe passt. Lange Überschriften sind wichtiger als die Quellenzeile. */
    data class Room(val rows: Int, val lines: Int, val labels: Boolean) {
        companion object {
            private const val FRAME = 56
            private const val GAP = 4

            fun of(height: Int, scale: Float, headlines: Int): Room {
                val label = 16 * scale
                val line = 20 * scale
                val rows = ((height - FRAME) / (GAP + line)).toInt().coerceIn(1, headlines.coerceIn(1, 3))
                val each = (height - FRAME).toFloat() / rows - GAP
                val withLabel = ((each - label) / line).toInt()
                return if (withLabel >= 2) Room(rows, minOf(withLabel, 3), true) else Room(rows, (each / line).toInt().coerceIn(1, 2), false)
            }
        }
    }
}
