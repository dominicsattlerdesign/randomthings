package de.morgennews.core

/** Eine Schlagzeile auf dem Startbildschirm, zusammen mit der Fassung für „Ergebnisse verbergen“. */
data class Headline(val title: String, val label: String, val link: String, val section: Section, val cover: Cover? = null) {
    fun title(hideResults: Boolean): String = if (hideResults && cover != null) cover.title else title

    /** Eine verdeckte Meldung öffnet nur die App, denn der Artikel verriete das Ergebnis. */
    fun opensArticle(hideResults: Boolean): Boolean = !hideResults || cover == null || cover.opensDirectly
}

/** Was das Widget zeigt. Beide Ansichten liegen bereit, damit das Umschalten sofort geht. */
data class WidgetContent(val updated: Long, val today: List<Headline>, val good: List<Headline>) {
    companion object {
        const val HEADLINES = 3

        fun of(edition: Edition, updated: Long) = WidgetContent(updated, edition.top.headlines(), edition.sections[Section.GOOD_NEWS].orEmpty().headlines())

        private fun List<Story>.headlines() = take(HEADLINES).map { s ->
            Headline(s.lead.title, if (s.section == Section.GOOD_NEWS) s.lead.source else "${s.section.title} · ${s.lead.source}", s.lead.link, s.section, Spoilers.cover(s.lead))
        }
    }
}
