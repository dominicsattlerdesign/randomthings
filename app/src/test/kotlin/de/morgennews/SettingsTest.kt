package de.morgennews

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import de.morgennews.core.Cover
import de.morgennews.core.FocusTopic
import de.morgennews.core.Headline
import de.morgennews.core.WidgetContent
import de.morgennews.core.Keyword
import de.morgennews.core.Lean
import de.morgennews.core.Section
import de.morgennews.data.SectionPlan
import de.morgennews.data.Selection
import de.morgennews.data.Settings
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {
    private val settings = Settings(PreferenceDataStoreFactory.create { File.createTempFile("einstellungen", ".preferences_pb").apply { delete() } })

    @Test fun `ohne Änderung gilt überall der Standard`() = runBlocking {
        assertEquals(Selection(), settings.selection.first())
        assertEquals(SectionPlan(), settings.sections.first())
    }

    @Test fun `Heute bleibt vorn und sichtbar, Unbekanntes und Fehlendes schadet nicht`() {
        val plan = SectionPlan.of(listOf(Section.KI, Section.HEUTE, Section.KI), setOf(Section.HEUTE, Section.USA))
        assertEquals(listOf(Section.HEUTE, Section.KI, Section.GOOD_NEWS), plan.order.take(3))
        assertEquals(Section.entries.size, plan.order.size)
        assertEquals(setOf(Section.USA), plan.hidden)
        assertEquals(plan, plan.move(Section.KI, -1))
        assertEquals(plan, plan.move(Section.HEUTE, 1))
        assertEquals(plan, plan.move(plan.order.last(), 1))
        assertEquals(Section.KI, plan.move(Section.KI, 1).order[2])
    }

    @Test fun `ein Wort steht nur in einer Liste, egal wie es geschrieben ist`() = runBlocking {
        settings.setKeyword(Keyword("Trump"), true)
        settings.setKeyword(Keyword("trump"), false)
        val ranking = settings.selection.first().ranking
        assertTrue(ranking.always.isEmpty())
        assertEquals(listOf(Keyword("trump")), ranking.never)
        settings.setKeyword(Keyword("TRUMP"), null)
        assertTrue(settings.selection.first().ranking.never.isEmpty())
    }

    @Test fun `Themen überstehen das Speichern, auch mit Umbrüchen und ganz ohne Themen`() = runBlocking {
        settings.setTopics(FocusTopic.default)
        assertEquals(FocusTopic.default, settings.selection.first().ranking.topics)
        settings.setTopics(listOf(FocusTopic("A\tB\nC", setOf(Section.USA), listOf("x*", "yy"))))
        assertEquals(listOf(FocusTopic("A B C", setOf(Section.USA), listOf("x*", "yy"))), settings.selection.first().ranking.topics)
        settings.setTopics(emptyList())
        assertTrue(settings.selection.first().ranking.topics.isEmpty())
    }

    @Test fun `eine entfernte Quelle hinterlässt nichts`() = runBlocking {
        val url = "https://a.de/feed?a=1|2"
        settings.setLean(url, Lean.LINKS); settings.setLean(url, Lean.MITTE); settings.setEnabled(url, false)
        assertEquals(mapOf(url to Lean.MITTE) to setOf(url), settings.selection.first().run { leans to disabled })
        settings.forget(url)
        assertEquals(Selection(), settings.selection.first())
    }

    @Test fun `Nur Good News am Morgen ruht, solange die Sparte ausgeblendet ist`() = runBlocking {
        settings.setMorning(settings.morning.first().copy(onlyGoodNews = true))
        settings.setSections(SectionPlan(hidden = setOf(Section.GOOD_NEWS)))
        assertFalse(settings.morning.first().onlyGoodNews)
        settings.setSections(SectionPlan())
        assertTrue(settings.morning.first().onlyGoodNews)
    }

    @Test fun `der Inhalt des Widgets übersteht das Speichern`() = runBlocking {
        assertEquals(null, settings.widget.first().content)
        val content = WidgetContent(7, listOf(Headline("A 1:0", "NBA · Q", "https://a.de/?x=1|2", Section.NBA, Cover("NBA: verdeckt", false)), Headline("B", "KI · Q", "https://a.de/b", Section.KI)), emptyList())
        settings.setWidget(content)
        assertEquals(content, settings.widget.first().content)
        settings.toggleWidget(3); settings.toggleWidget(4); settings.toggleWidget(3)
        assertEquals(setOf(4), settings.widget.first().good)
        settings.forgetWidgets(listOf(4))
        assertTrue(settings.widget.first().good.isEmpty())
    }
}
