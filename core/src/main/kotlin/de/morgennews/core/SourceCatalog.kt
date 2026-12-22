package de.morgennews.core

/** Die mitgelieferte Quellenliste aus `resources/feeds`. */
object SourceCatalog {
    val all: List<Source> by lazy {
        merge(
            read("quellen.tsv") + read("am_handy_pruefen.tsv", confirmed = false) + read("videokanaele.tsv", isVideo = true),
        )
    }

    private fun read(file: String, isVideo: Boolean = false, confirmed: Boolean = true): List<Source> {
        val stream = requireNotNull(javaClass.getResourceAsStream("/feeds/$file")) { "Quellenliste $file fehlt" }
        return stream.bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line ->
                val (section, name, language, lean, url) = line.split('\t')
                Source(name, url, language, Lean.of(lean), setOf(requireNotNull(Section.of(section)) { "Unbekannte Sparte: $line" }), isVideo, confirmed)
            }
    }

    /** Dieselbe Adresse in mehreren Sparten wird nur einmal abgerufen. */
    private fun merge(sources: List<Source>): List<Source> =
        sources.groupBy { it.url }.values.map { same -> same.first().copy(sections = same.flatMap { it.sections }.toSet()) }
}
