package de.morgennews.translation

import de.morgennews.core.ModelFile
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request

/** Lädt die Sprachpakete und hebt sie im internen Speicher auf. Übernommen wird nur, was zur hinterlegten Prüfsumme passt. */
class ModelStore(
    private val directory: File,
    private val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build(),
) {
    fun file(model: ModelFile) = File(directory, "${model.pair}/${model.name}")

    fun isPresent(model: ModelFile) = file(model).length() == model.bytes

    /** @param onBytes bekommt laufend die Zahl der bisher geladenen Bytes und darf den Download durch eine Ausnahme abbrechen. */
    suspend fun download(model: ModelFile, onBytes: (Long) -> Unit): Unit = runInterruptible(Dispatchers.IO) {
        val target = file(model).apply { parentFile!!.mkdirs() }
        val part = File(target.path + ".teil")
        try {
            val request = Request.Builder().url(model.url).header("User-Agent", "Mozilla/5.0 (compatible; MorgenNews/1.0)").build()
            val digest = MessageDigest.getInstance("SHA-256")
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Server antwortet mit Fehler ${response.code}")
                unpacked(Counting(response.body.byteStream(), onBytes)).use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            if (total > model.bytes) throw IOException("Sprachpaket ist zu groß")
                            digest.update(buffer, 0, n)
                            output.write(buffer, 0, n)
                        }
                    }
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != model.sha256) throw IOException("Sprachpaket ist beschädigt")
            if (!part.renameTo(target)) throw IOException("Sprachpaket lässt sich nicht speichern")
        } finally {
            part.delete()
        }
    }

    /** Je nach Server ist die Datei beim Lesen schon entpackt. */
    private fun unpacked(raw: InputStream): InputStream {
        val input = PushbackInputStream(raw, 2)
        val first = input.read()
        val second = input.read()
        if (second >= 0) input.unread(second)
        if (first >= 0) input.unread(first)
        return if (first == 0x1f && second == 0x8b) GZIPInputStream(input, 64 * 1024) else input
    }

    private class Counting(input: InputStream, private val onBytes: (Long) -> Unit) : FilterInputStream(input) {
        private var count = 0L
        override fun read(): Int = super.read().also { if (it >= 0) onBytes(++count) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also {
            if (it > 0) { count += it; onBytes(count) }
        }
    }
}
