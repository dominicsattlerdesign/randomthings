package de.morgennews

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.morgennews.core.ModelFile
import de.morgennews.translation.ModelStore
import de.morgennews.translation.MozillaLanguagePack
import de.morgennews.translation.PackState
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.buffer
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Durchläuft Download und Start des Übersetzers auf einem Gerät ohne Internet. Aufruf mit `-e packs /data/local/tmp/packs`,
 * dort liegen die gepackten Dateien als `en-de-model` und so weiter. Die erste Antwort bricht mittendrin ab.
 */
@RunWith(AndroidJUnit4::class)
class DownloadProbe {
    @Test fun run() = runBlocking {
        val path = InstrumentationRegistry.getArguments().getString("packs")
        assumeNotNull(path)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        fun say(text: String) = instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\n$text\n") })
        var requests = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val model = ModelFile.all.first { it.url == chain.request().url.toString() }
            val from = chain.request().header("Range")!!.removePrefix("bytes=").removeSuffix("-").toLong()
            val input = File(path, "${model.pair}-${model.name}").inputStream().apply { skip(from) }
            say("Abruf ${model.pair}/${model.name} ab $from")
            val broken = ++requests == 1
            val body = object : java.io.FilterInputStream(input) {
                var sent = 0L
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (broken && sent > 5_000_000) throw IOException("Verbindung weg")
                    return super.read(b, off, len).also { sent += it }
                }
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(206).message("OK").body(body.source().buffer().asResponseBody()).build()
        }.build()
        val directory = File(context.noBackupFilesDir, "probe").apply { deleteRecursively() }
        val pack = MozillaLanguagePack(context, ModelStore(directory, http))
        pack.prepare(setOf("en", "es"), allowMobileData = true)
        say("Stand nach dem Laden: ${pack.state.value}")
        assertEquals(PackState.Ready, pack.state.value)
        val result = runCatching { pack.translate("Lakers win again", "en") }
        say("Übersetzung: $result, Stand: ${pack.state.value}")
        pack.release()
        directory.deleteRecursively()
        Unit
    }
}
