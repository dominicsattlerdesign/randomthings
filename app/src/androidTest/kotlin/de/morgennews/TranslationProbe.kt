package de.morgennews

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.morgennews.core.HeadlineTranslator
import de.morgennews.core.SourceCatalog
import de.morgennews.core.TranslationEngine
import de.morgennews.translation.MozillaLanguagePack
import de.morgennews.translation.PackState
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Schickt Schlagzeilen („Sprache<Tab>Quelle<Tab>Titel“) auf einem Gerät durch die echte Übersetzung.
 * Aufruf mit `-e probe /data/local/tmp/ein.tsv`; das Ergebnis liegt in `files/probe.tsv`:
 * Titel, fertige Übersetzung, Zahl der Durchläufe.
 */
@RunWith(AndroidJUnit4::class)
class TranslationProbe {
    @Test fun run() = runBlocking {
        val path = InstrumentationRegistry.getArguments().getString("probe")
        assumeNotNull(path)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val rows = File(path!!).readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        val pack = MozillaLanguagePack(context)
        pack.prepare(rows.map { it[0] }.toSet(), allowMobileData = false)
        assertEquals(PackState.Ready, pack.state.value)
        var calls = 0
        val translator = HeadlineTranslator(TranslationEngine { text, from -> calls++; pack.translate(text, from) })
        val sections = SourceCatalog.all.associate { it.name to it.sections }
        File(context.filesDir, "probe.tsv").printWriter().use { out ->
            for ((language, source, title) in rows) {
                calls = 0
                val german = translator.translate(title, language, sections[source].orEmpty())
                out.println("$title\t${german ?: "VERWORFEN"}\t$calls")
                out.flush()
            }
        }
        pack.release()
    }
}
