package de.morgennews.translation

import de.morgennews.core.ModelFile
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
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

    /**
     * Setzt einen abgebrochenen Download fort, statt von vorn zu beginnen.
     * @param onBytes bekommt laufend die Zahl der bisher geladenen Bytes und darf den Download durch eine Ausnahme abbrechen.
     */
    suspend fun download(model: ModelFile, onBytes: (Long) -> Unit): Unit = runInterruptible(Dispatchers.IO) {
        val target = file(model).apply { parentFile!!.mkdirs() }
        val part = File(target.path + ".teil")
        fetch(model, part, onBytes)
        val unpacked = File(target.path + ".neu")
        try {
            unpack(model, part, unpacked)
            if (!unpacked.renameTo(target)) throw IOException("Sprachpaket lässt sich nicht speichern")
        } finally {
            unpacked.delete()
            part.delete()
        }
    }

    private fun fetch(model: ModelFile, part: File, onBytes: (Long) -> Unit) {
        val have = part.length()
        val request = Request.Builder().url(model.url).header("User-Agent", "Mozilla/5.0 (compatible; MorgenNews/1.0)")
            .header("Accept-Encoding", "gzip").header("Range", "bytes=$have-").build()
        http.newCall(request).execute().use { response ->
            if (response.code == 416) {
                // Die Datei war schon vollständig, die Prüfsumme entscheidet.
                if (have == 0L) throw IOException("Server antwortet mit Fehler 416")
                return
            }
            if (!response.isSuccessful) throw IOException("Server antwortet mit Fehler ${response.code}")
            val resumed = response.code == 206
            var total = if (resumed) have else 0L
            response.body.byteStream().use { input ->
                FileOutputStream(part, resumed).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        total += n
                        if (total > model.bytes + 1_000_000) {
                            part.delete()
                            throw IOException("Sprachpaket ist zu groß")
                        }
                        onBytes(total)
                    }
                }
            }
        }
    }

    private fun unpack(model: ModelFile, part: File, target: File) {
        val digest = MessageDigest.getInstance("SHA-256")
        val packed = part.inputStream().use { it.read() == 0x1f && it.read() == 0x8b }
        val raw = part.inputStream().buffered(64 * 1024)
        (if (packed) GZIPInputStream(raw, 64 * 1024) else raw).use { input ->
            target.outputStream().use { output ->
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
        if (digest.digest().joinToString("") { "%02x".format(it) } != model.sha256) throw IOException("Sprachpaket ist beschädigt")
    }
}
