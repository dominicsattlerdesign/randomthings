package de.morgennews.core

import java.net.HttpURLConnection
import java.net.URI
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Ruft alle bestätigten Quellen wirklich ab. Nur mit `LIVE=1`, damit normale Testläufe kein Netz brauchen. */
class LiveFeedTest {
    @Test fun `alle bestätigten Quellen sind lesbar`() {
        assumeTrue(System.getenv("LIVE") == "1")
        val pool = Executors.newFixedThreadPool(16)
        val results = SourceCatalog.all.filter { it.confirmed }.map { s -> s to pool.submit(Callable { runCatching { fetch(s) } }) }
            .map { (s, f) -> s to f.get() }
        pool.shutdown()
        for ((s, r) in results) println("%-28s %s".format(s.name, r.fold({ items ->
            val free = items.filterNot(Paywall::isPaid)
            val routed = Section.entries.associateWith { sec -> free.count { sec in SectionRouter.sectionsFor(s, it) } }.filterValues { it > 0 }
            val future = items.count { it.published?.isAfter(Instant.now() + Duration.ofMinutes(10)) == true }
            "n=${items.size} plus=${items.size - free.size} ohneDatum=${items.count { it.published == null }} zukunft=$future " +
                "bild=${items.count { it.imageUrl != null }} anriss=${items.count { it.teaser != null }} ${routed.map { "${it.key.id}:${it.value}" }}"
        }, { "FEHLER $it" })))
        for ((s, r) in results.shuffled(java.util.Random(1)).take(14)) r.getOrNull()?.firstOrNull()?.let { println("· ${s.name}: ${it.title} || ${it.teaser} || ${it.author}") }
        assertEquals(emptyList<String>(), results.filter { it.second.isFailure }.map { it.first.name })
    }

    private fun fetch(s: Source): List<FeedItem> {
        val c = URI(s.url).toURL().openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (compatible; MorgenNews/1.0)")
        return FeedParser.parse(c.inputStream.use { it.readBytes() })
    }
}
