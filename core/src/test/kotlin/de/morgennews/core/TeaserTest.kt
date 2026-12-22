package de.morgennews.core

import org.junit.Assert.assertEquals
import org.junit.Test

class TeaserTest {
    @Test fun `Wiederholungen am Anfang fallen weg`() {
        fun clean(teaser: String) = Teaser.clean(teaser, "New Species Discovered: 57 Finds", "Happy Eco News")
        assertEquals("Scientists found 57 species.", clean("Happy Eco News New Species Discovered: 57 Finds Scientists found 57 species."))
        assertEquals("Mehr dazu.", clean("New Species Discovered: 57 Finds – Mehr dazu."))
        assertEquals(null, clean("New Species Discovered: 57 Finds"))
        assertEquals("Happy Eco News berichtet aus Argentinien.", clean("Happy Eco News berichtet aus Argentinien."))
        assertEquals("Ein ganz normaler Anriss.", clean("Ein ganz normaler Anriss."))
    }
}
