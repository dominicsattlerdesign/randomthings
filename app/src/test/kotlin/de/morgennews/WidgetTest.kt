package de.morgennews

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import de.morgennews.core.Cover
import de.morgennews.core.Headline
import de.morgennews.core.Section
import de.morgennews.core.WidgetContent
import de.morgennews.data.WidgetState
import de.morgennews.morning.Morning
import de.morgennews.widget.NewsWidget
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Baut die Ansichten des Widgets wirklich auf und misst, ob alles hineinpasst. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "de-w400dp-h850dp-xhdpi")
class WidgetTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val long = "Bundesverfassungsgericht verhandelt über das neue Wahlrecht und die Folgen für kleine Parteien im Bundestag"
    private val content = WidgetContent(
        1_798_003_800_000,
        listOf(Headline("Lakers gewinnen 109:108", "NBA · ESPN", "https://a.de/n", Section.NBA, Cover("NBA: Meldung mit möglichem Ergebnis", false)), Headline(long, "Deutschland · ZDFheute", "https://a.de/d", Section.DEUTSCHLAND), Headline("Zinsen bleiben, wo sie sind", "Wirtschaft · BBC", "https://a.de/w", Section.WIRTSCHAFT)),
        listOf(Headline("Seltene Wale kehren zurück", "Good News Magazin", "https://a.de/g", Section.GOOD_NEWS)),
    )
    private fun state(content: WidgetContent? = this.content, hide: Boolean = false, hidden: Boolean = false, scale: Float = 1f, good: Set<Int> = emptySet()) = WidgetState(content, hide, hidden, scale, good)

    private fun show(state: WidgetState, height: Int = 250, name: String? = null): View {
        val view = NewsWidget.views(context, 1, state, height).apply(context, FrameLayout(context))
        val density = context.resources.displayMetrics.density
        view.measure(View.MeasureSpec.makeMeasureSpec((320 * density).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((height * density).toInt(), View.MeasureSpec.EXACTLY))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        name?.let { n ->
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            File("build/screenshots/widget-$n.png").apply { parentFile!!.mkdirs() }.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return view
    }
    private fun View.words(id: Int) = findViewById<TextView>(id).text.toString()
    private fun View.shows(id: Int) = findViewById<View>(id).visibility == View.VISIBLE
    private fun started() = shadowOf(context as Application).nextStartedActivity

    @Test fun `drei Schlagzeilen mit Quelle und Stand, ein Tipp öffnet den Artikel`() {
        val view = show(state(), name = "heute")
        assertEquals(listOf("Lakers gewinnen 109:108", long, "Zinsen bleiben, wo sie sind"), listOf(R.id.title1, R.id.title2, R.id.title3).map { view.words(it) })
        assertEquals("Deutschland · ZDFheute", view.words(R.id.label2))
        assertEquals("Stand: 23. Dez., 06:30", view.words(R.id.stand))
        view.findViewById<View>(R.id.row2).performClick()
        started().let { assertEquals("https://a.de/d" to MainActivity::class.java.name, it.getStringExtra(MainActivity.ARTICLE) to it.component?.className) }
        view.findViewById<View>(R.id.head).performClick()
        assertEquals("heute", started().getStringExtra(Morning.OPENS))
    }

    @Test fun `Only Good News zeigt nur Gutes, der Knopf meldet dieses Widget`() {
        val view = show(state(good = setOf(1)), name = "gut")
        assertEquals("Seltene Wale kehren zurück", view.words(R.id.title1))
        assertEquals(listOf(true, false, false), listOf(R.id.row1, R.id.row2, R.id.row3).map { view.shows(it) })
        view.findViewById<View>(R.id.head).performClick()
        assertEquals("goodnews", started().getStringExtra(Morning.OPENS))
        view.findViewById<View>(R.id.toggle).performClick()
        val sent = shadowOf(context as Application).broadcastIntents.last()
        assertEquals(NewsWidget.TOGGLE to 1, sent.action to sent.getIntExtra("appWidgetId", 0))
        // Ein anderes Widget bleibt, wie es ist.
        assertEquals("Lakers gewinnen 109:108", show(state(good = setOf(2))).words(R.id.title1))
    }

    @Test fun `verdeckte Ergebnisse öffnen nur die App`() {
        val view = show(state(hide = true))
        assertEquals("NBA: Meldung mit möglichem Ergebnis", view.words(R.id.title1))
        view.findViewById<View>(R.id.row1).performClick()
        assertEquals("nba", started().getStringExtra(Morning.OPENS))
    }

    @Test fun `ist die Sparte ausgeblendet, gibt es keinen Knopf`() {
        val view = show(state(hidden = true, good = setOf(1)))
        assertEquals("Lakers gewinnen 109:108", view.words(R.id.title1))
        assertTrue(!view.shows(R.id.toggle))
    }

    @Test fun `ohne Ausgabe steht ein Hinweis da`() {
        assertTrue(show(state(null), name = "leer").words(R.id.note).startsWith("Öffne einmal die App"))
        assertEquals("Bald gibt es wieder etwas Schönes.", show(state(content.copy(good = emptyList()), good = setOf(1))).words(R.id.note))
    }

    @Test fun `in jeder Größe passt der Text in seine Zeile`() {
        for (height in listOf(110, 140, 180, 220, 260, 400)) for (scale in listOf(0.9f, 1f, 1.35f)) {
            val view = show(state(scale = scale), height, if (scale == 1f) "hoehe$height" else null)
            for ((row, title) in listOf(R.id.row1 to R.id.title1, R.id.row2 to R.id.title2, R.id.row3 to R.id.title3)) if (view.shows(row)) {
                val box = view.findViewById<View>(row)
                val text = view.findViewById<View>(title)
                assertTrue("$height dp, $scale: ${text.top}..${text.bottom} in ${box.height}", text.top >= 0 && text.bottom <= box.height)
            }
        }
    }

    /** Die Auswahl des Startbildschirms zeigt bis Android 11 dieses Bild. Es liegt als `drawable-nodpi/widget_preview.png` in der App. */
    @Test fun `Vorschaubild`() {
        fun example(label: Int, title: Int) = Headline(context.getString(title), context.getString(label), "https://a.de", Section.DEUTSCHLAND)
        show(state(content.copy(today = listOf(example(R.string.widget_example_label1, R.string.widget_example_title1), example(R.string.widget_example_label2, R.string.widget_example_title2), example(R.string.widget_example_label3, R.string.widget_example_title3)))), name = "vorschau")
    }

    @Test @Config(qualifiers = "de-night-xhdpi") fun `dunkel`() { show(state(), name = "dunkel") }
}
