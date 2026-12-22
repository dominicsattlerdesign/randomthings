package de.morgennews.core

import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Rechnet eine echte Ausgabe durch und schreibt sie lesbar auf. Die Tabelle legt `NavigationTest` mit `LIVE=1` an. */
class EditionReportTest {
    @Test fun `echte Ausgabe zum Nachlesen`() {
        val file = File("../app/build/ausgabe.tsv")
        assumeTrue(System.getenv("REPORT") == "1" && file.exists())
        val sources = SourceCatalog.all.associateBy { it.url }
        val items = file.readLines().map { it.split('\t') }.mapNotNull { f ->
            val source = sources[f[1]] ?: return@mapNotNull null
            NewsItem(f[0], f[5], f[6].ifEmpty { null }, source.name, source.publisher, source.lean, f[2].toLong(), f[4].split(',').mapNotNull(Section::of).toSet(), f[7], f[3].isNotEmpty())
        }
        val start = System.currentTimeMillis()
        val edition = Ranking().edition(items, items.maxOf { it.published })
        println("${items.size} Meldungen in ${System.currentTimeMillis() - start} ms")
        File("build/ausgabe.txt").printWriter().use { out ->
            fun show(s: Story) {
                out.println("%4d %s%s [%s] %s".format(s.score, if (s.focus != null) "*" else " ", if (s.lifted) "^" else " ", s.lead.source, s.lead.title))
                out.println("        " + s.points.joinToString { "${it.text} ${it.value}" })
                s.others.forEach { out.println("        = [${it.source}] ${it.title}") }
            }
            out.println("== DAS WICHTIGSTE"); edition.top.forEach(::show)
            for ((section, list) in edition.today) { out.println("== HEUTE ${section.title}"); list.forEach(::show) }
            for ((section, list) in edition.sections) { out.println("== ${section.title}"); list.forEach(::show) }
            out.println("== ALLE GRUPPEN")
            Duplicates.group(items).filter { it.size > 1 }.forEach { g -> out.println("--"); g.forEach { out.println("  [${it.source}] ${it.title}") } }
        }
    }
}
