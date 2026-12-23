package de.morgennews.data

import de.morgennews.core.FeedAddress
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface FetchResult {
    data object NotModified : FetchResult
    class Loaded(val body: ByteArray, val charset: String?, val etag: String?, val lastModified: String?, val url: String) : FetchResult
}

/** Holt einen Feed schonend: nur bei Änderungen, mit Zeitlimit und Größengrenze. */
class FeedClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build(),
    /** Wartezeiten vor einem neuen Versuch in Millisekunden. */
    private val retries: List<Long> = listOf(2_000, 6_000),
) {
    /** Der Server ist nur gerade überlastet. Vor allem die Feeds von YouTube antworten zeitweise so. */
    private class Overloaded(code: Int) : IOException("Server antwortet mit Fehler $code")

    suspend fun fetch(url: String, etag: String? = null, lastModified: String? = null, accept: String = FEEDS): FetchResult {
        for (pause in retries) try {
            return fetchOnce(url, etag, lastModified, accept)
        } catch (_: Overloaded) {
            delay(pause)
        }
        return fetchOnce(url, etag, lastModified, accept)
    }

    private suspend fun fetchOnce(url: String, etag: String?, lastModified: String?, accept: String): FetchResult = runInterruptible(Dispatchers.IO) {
        val request = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (compatible; MorgenNews/1.0)")
            .header("Accept", accept)
            .apply {
                // Ohne Antwort auf die Cookie-Abfrage zeigt YouTube in Europa keine Kanalseite. „CAI“ heißt: alles ablehnen.
                if (FeedAddress.isYouTube(url) && "/feeds/" !in url) header("Cookie", "SOCS=CAI")
                etag?.let { header("If-None-Match", it) }
                lastModified?.let { header("If-Modified-Since", it) }
            }.build()
        http.newCall(request).execute().use { response ->
            if (response.code == 304) return@use FetchResult.NotModified
            // Mit 415 antwortet das IW Köln gelegentlich ohne Grund, der nächste Versuch klappt.
            if (response.code in 502..504 || response.code == 415) throw Overloaded(response.code)
            if (!response.isSuccessful) throw IOException("Server antwortet mit Fehler ${response.code}")
            val source = response.body.source()
            source.request(MAX_BYTES + 1)
            if (source.buffer.size > MAX_BYTES) throw IOException("Feed ist zu groß")
            FetchResult.Loaded(
                body = source.readByteArray(),
                charset = response.body.contentType()?.charset()?.name(),
                etag = response.header("ETag"),
                lastModified = response.header("Last-Modified"),
                url = response.request.url.toString(),
            )
        }
    }

    companion object {
        private const val FEEDS = "application/rss+xml, application/atom+xml, application/xml, text/xml, */*;q=0.5"
        const val PAGES = "text/html, application/xhtml+xml, */*;q=0.5"
        const val DATA = "application/json"
        private const val MAX_BYTES = 8L * 1024 * 1024
    }
}
