package de.morgennews.translation

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Führt Mozillas WebAssembly-Programm in einem unsichtbaren WebView aus. Das WebView darf nicht ins Netz:
 * Es bekommt nur die Dateien, die [open] kennt. Das Gegenstück ist `assets/bergamot/engine.js`.
 */
internal class BergamotWebView private constructor(private val open: (path: String) -> InputStream?) : AutoCloseable {
    private lateinit var view: WebView
    private val loaded = mutableSetOf<String>()
    private val waiting = ConcurrentHashMap<Int, CompletableDeferred<String>>()
    private val nextId = AtomicInteger()
    @Volatile var closed = false
        private set

    private inner class Bridge {
        @JavascriptInterface fun done(id: Int, result: String) { waiting.remove(id)?.complete(result) }
        @JavascriptInterface fun failed(id: Int, message: String) { waiting.remove(id)?.completeExceptionally(IOException(message)) }
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
            val path = request.url.toString().removePrefix(BASE)
            if (path.isEmpty()) return response("text/html", ByteArrayInputStream(PAGE.toByteArray()))
            // Ein Fehler hier würde die ganze App beenden, etwa wenn das WebView von sich aus nach „favicon.ico“ fragt.
            val data = if (request.url.toString().startsWith(BASE)) try { open(path) } catch (_: IOException) { null } else null
            return if (data != null) response(if (path.endsWith(".js")) "text/javascript" else "application/octet-stream", data)
            else WebResourceResponse("text/plain", "utf-8", 404, "Nicht vorhanden", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        }

        private fun response(type: String, data: InputStream) = WebResourceResponse(type, "utf-8", data)

        /** Android hat die Umgebung beendet, etwa bei Speichermangel. Ohne diese Antwort würde es auch die App beenden. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            close(if (detail.didCrash()) "Browserteil abgestürzt" else "Android hat den Browserteil beendet, vermutlich zu wenig Arbeitsspeicher")
            return true
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(context: Context) {
        view = WebView(context)
        view.settings.javaScriptEnabled = true
        view.settings.allowFileAccess = false
        view.settings.allowContentAccess = false
        view.settings.safeBrowsingEnabled = false // Es gibt nur eigene Dateien zu sehen.
        view.webViewClient = Client()
        view.addJavascriptInterface(Bridge(), "app")
        view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        view.loadUrl(BASE)
    }

    /** Wertet einen JavaScript-Ausdruck aus und wartet auf sein Ergebnis, auch wenn es ein Promise ist. */
    private suspend fun run(expression: String): String {
        val id = nextId.incrementAndGet()
        val result = CompletableDeferred<String>()
        waiting[id] = result
        if (closed) throw IOException("Die Übersetzung wurde beendet")
        val script = "Promise.resolve().then(() => $expression).then((r) => app.done($id, String(r)), (e) => app.failed($id, String(e)));"
        withContext(Dispatchers.Main) { if (!closed) view.evaluateJavascript(script, null) }
        try {
            return withTimeoutOrNull(TIMEOUT_MILLIS) { result.await() } ?: throw IOException("Zeitlimit überschritten")
        } finally {
            waiting.remove(id)
        }
    }

    suspend fun translate(text: String, route: List<String>): String {
        for (pair in route) if (pair !in loaded) {
            run("Promise.all(['model', 'shortlist', 'vocab'].map((n) => engine.read('$pair/' + n))).then((b) => engine.load('$pair', ...b))")
            loaded += pair
        }
        return run("engine.translate(${JSONArray(route)}, ${JSONObject.quote(text)})")
    }

    override fun close() = close("Die Übersetzung wurde beendet")

    @Synchronized private fun close(reason: String) {
        if (closed) return
        closed = true
        waiting.values.forEach { it.completeExceptionally(IOException(reason)) }
        // view.post würde warten, bis das WebView angezeigt wird, also für immer. Der Arbeitsspeicher bliebe belegt.
        Handler(Looper.getMainLooper()).post { if (::view.isInitialized) view.destroy() }
    }

    companion object {
        /** `.invalid` gibt es laut Standard nie wirklich. */
        private const val BASE = "https://uebersetzer.invalid/"
        private const val PAGE = "<!doctype html><script src=\"engine.js\"></script><script>app.done(0, 'bereit')</script>"
        private const val TIMEOUT_MILLIS = 5 * 60_000L

        suspend fun start(context: Context, open: (String) -> InputStream?): BergamotWebView {
            val engine = BergamotWebView(open)
            val ready = CompletableDeferred<String>()
            engine.waiting[0] = ready
            withContext(Dispatchers.Main + NonCancellable) { engine.create(context.applicationContext) }
            try {
                withTimeoutOrNull(60_000) { ready.await() } ?: throw IOException("Zeitlimit überschritten")
                engine.run("Promise.all([engine.read('bergamot.wasm'), engine.read('glue.js')]).then(([wasm, glue]) => engine.start(wasm, glue))")
            } catch (e: Throwable) {
                engine.close()
                throw e
            }
            return engine
        }
    }
}
