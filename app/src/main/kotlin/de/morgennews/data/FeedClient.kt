package de.morgennews.data

import de.morgennews.core.FeedAddress
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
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
) {
    suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult = runInterruptible(Dispatchers.IO) {
        val request = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (compatible; MorgenNews/1.0)")
            .header("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, */*;q=0.5")
            .apply {
                // Ohne Antwort auf die Cookie-Abfrage zeigt YouTube in Europa keine Kanalseite. „CAI“ heißt: alles ablehnen.
                if (FeedAddress.isYouTube(url) && "/feeds/" !in url) header("Cookie", "SOCS=CAI")
                etag?.let { header("If-None-Match", it) }
                lastModified?.let { header("If-Modified-Since", it) }
            }.build()
        http.newCall(request).execute().use { response ->
            if (response.code == 304) return@use FetchResult.NotModified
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

    private companion object {
        const val MAX_BYTES = 8L * 1024 * 1024
    }
}
