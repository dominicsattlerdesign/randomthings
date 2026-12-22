package de.morgennews.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourcesTest {
    private fun item(title: String, link: String = "https://a.de/1", teaser: String? = null) =
        FeedItem(title, link, teaser, null, null, null, null, emptyList(), null, false)
    private fun source(name: String) = SourceCatalog.all.first { it.name == name && !it.isVideo }

    @Test fun `jede Nachrichtensparte hat zwei, Good News und Tiefgang sechs bestätigte Quellen`() {
        for (section in Section.entries - Section.HEUTE - Section.VIDEOS) {
            val n = SourceCatalog.all.count { section in it.sections && it.confirmed && !it.isVideo }
            val min = if (section == Section.GOOD_NEWS || section == Section.TIEFGANG) 6 else 2
            assertTrue("${section.title}: $n", n >= min)
        }
        assertTrue(SourceCatalog.all.any { it.name == "Geld für die Welt" && Section.TIEFGANG in it.sections })
    }

    @Test fun `Adressen sind eindeutig und verschlüsselt`() {
        val urls = SourceCatalog.all.map { it.url }
        assertEquals(urls.size, urls.toSet().size)
        assertTrue(urls.all { it.startsWith("https://") })
        assertEquals(setOf(Section.ENERGIE, Section.KI), source("heise").sections)
    }

    @Test fun `gemischte Feeds werden nach Inhalt verteilt`() {
        val srf = source("SRF International")
        assertEquals(setOf(Section.USA), SectionRouter.sectionsFor(srf, item("Trump trifft Senatoren in Washington")))
        assertTrue(SectionRouter.sectionsFor(srf, item("Türkei – Kind aus Haus geborgen")).isEmpty())
        val taz = source("taz Politik")
        assertTrue(SectionRouter.sectionsFor(taz, item("Angriffe auf Großstadt in Sudan", teaser = "Zivile Tote in Nyala.")).isEmpty())
        assertEquals(setOf(Section.DEUTSCHLAND), SectionRouter.sectionsFor(taz, item("Frische Unterstützung für rot-grün-rote Koalition in Berlin")))
        val heise = source("heise")
        assertEquals(setOf(Section.ENERGIE, Section.KI), SectionRouter.sectionsFor(heise, item("KI-Modell schreibt Code")))
        assertEquals(setOf(Section.ENERGIE), SectionRouter.sectionsFor(heise, item("Kia zeigt neues E-Auto")))
    }

    @Test fun `Videos landen zusätzlich in der Sammelsparte`() {
        val nba = SourceCatalog.all.first { it.isVideo && it.name == "NBA" }
        assertEquals(setOf(Section.NBA, Section.VIDEOS), SectionRouter.sectionsFor(nba, item("Highlights")))
    }
}
