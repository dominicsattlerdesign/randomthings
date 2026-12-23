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

    /** Mit ENGINE_CMD (siehe TranslationTest) zusätzlich je Quelle einen fremdsprachigen Artikel ganz übersetzen. */
    @Test fun `ganze Artikel übersetzen`() {
        val folder = File(System.getenv("SEITEN") ?: return)
        val process = ProcessBuilder(System.getenv("ENGINE_CMD") ?: return).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val input = process.inputStream.bufferedReader()
        val output = process.outputStream.bufferedWriter()
        val translator = HeadlineTranslator({ text, from -> output.write("$from\t$text\n"); output.flush(); checkNotNull(input.readLine()) })
        val report = StringBuilder()
        val rows = File(folder, "liste.tsv").readLines().map { it.split('\t') }.filter { File(folder, it[0]).length() > 0 }.distinctBy { it[1] }
        var articles = 0
        for ((file, source, url, title) in rows) {
            val text = ArticleText.of(File(folder, file).readBytes(), null, url, title) ?: continue
            val language = LanguageGuess.of(text.blocks.joinToString(" ") { it.text }) ?: continue
            if (language == "de" || ++articles > 14) continue
            val start = System.nanoTime()
            var kept = 0
            val german = text.blocks.map { b -> kotlinx.coroutines.runBlocking { translator.translateParagraph(b.text, language, emptySet()) }.also { if (it == b.text) kept++ } }
            report.append("######## $source | ${text.blocks.size} Absätze, $kept unverändert, ${(System.nanoTime() - start) / 1_000_000} ms\n")
            text.blocks.zip(german).forEach { (a, b) -> report.append("  ${a.text}\n   → $b\n") }
        }
        output.close(); process.destroy()
        File("build/artikel_de.txt").writeText(report.toString())
    }
}
