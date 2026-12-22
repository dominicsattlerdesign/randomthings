package de.morgennews

import de.morgennews.core.ModelFile
import de.morgennews.translation.ModelStore
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private val content = ByteArray(300_000) { (it * 7).toByte() }

    @Before fun setUp() = server.start()
    @After fun tearDown() = server.close()

    private fun gzip(bytes: ByteArray) = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()
    private fun respond(bytes: ByteArray) = server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(bytes)).build())
    private fun model(bytes: ByteArray = content) = ModelFile(
        "en-de", "model", server.url("/m.gz").toString(), 1, bytes.size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) },
    )

    @Test fun `lädt, entpackt und meldet den Fortschritt`() = runBlocking {
        val packed = gzip(content)
        respond(packed)
        val store = ModelStore(folder.root)
        var progress = 0L
        assertFalse(store.isPresent(model()))
        store.download(model()) { progress = it }
        assertTrue(store.isPresent(model()))
        assertArrayEquals(content, store.file(model()).readBytes())
        assertEquals(packed.size.toLong(), progress)
        respond(content)
        store.download(model()) {}
        assertArrayEquals(content, store.file(model()).readBytes())
    }

    @Test fun `Beschädigtes, Abgebrochenes und zu Großes wird verworfen`() {
        val store = ModelStore(folder.root)
        fun fails(bytes: ByteArray, onBytes: (Long) -> Unit = {}) {
            respond(bytes)
            assertThrows(IOException::class.java) { runBlocking { store.download(model(), onBytes) } }
            assertEquals(emptyList<String>(), folder.root.walk().filter { it.isFile }.map { it.name }.toList())
        }
        fails(gzip(content.copyOf().also { it[5] = 99 }))
        fails(gzip(content + 1))
        fails(gzip(content)) { throw IOException("kein WLAN mehr") }
    }

    @Test fun `echte Sprachpakete lassen sich laden`() = runBlocking {
        assumeTrue(System.getenv("LIVE") == "1")
        val store = ModelStore(folder.root)
        for (model in ModelFile.all) {
            var progress = 0L
            store.download(model) { progress = it }
            assertTrue(store.isPresent(model))
            assertEquals(model.downloadBytes, progress)
        }
    }
}
