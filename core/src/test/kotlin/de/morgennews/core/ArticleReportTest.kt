package de.morgennews.core

import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Liest gespeicherte Artikelseiten (`SEITEN=<Ordner>` mit `liste.tsv`: Datei, Quelle, Adresse, Überschrift) und schreibt, was die App davon zeigen würde. */
class ArticleReportTest {
    @Test fun `echte Artikelseiten`() {
        val folder = System.getenv("SEITEN")?.let(::File)
        assumeTrue(folder != null)
        val report = File("build/artikel.txt").printWriter()
        File(folder, "liste.tsv").readLines().map { it.split('\t') }.forEach { (file, source, url, title) ->
            val page = File(folder, file).takeIf { it.length() > 0 }
            val text = page?.let { ArticleText.of(it.readBytes(), null, url, title) }
            println("${if (page == null) "LEER" else if (text == null) "NICHTS" else "ok"}\t$source\t${text?.blocks?.size}\t${text?.blocks?.sumOf { it.text.length }}${if (text?.partial == true) "\tTEIL" else ""}")
            report.println("\n######## $source | $title | $url")
            text?.blocks?.forEach { report.println("${it.kind.id} ${it.text}") }
        }
        report.close()
    }
}
