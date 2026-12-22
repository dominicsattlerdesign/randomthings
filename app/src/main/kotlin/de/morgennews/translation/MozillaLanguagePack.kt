package de.morgennews.translation

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.webkit.WebView
import de.morgennews.core.ModelFile
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Mozillas Übersetzer aus Firefox. Er läuft auf dem Gerät in einer abgeschotteten Umgebung ohne Netzzugriff. */
class MozillaLanguagePack(
    private val context: Context,
    private val store: ModelStore = ModelStore(File(context.noBackupFilesDir, "sprachpakete")),
    private val catalog: List<ModelFile> = ModelFile.all,
) : LanguagePack {
    override val credit: String? = null
    override val legalNotice =
        "Übersetzer: Bergamot 0.4.9 (Mozilla und Partner), Sprachmodelle: Firefox Translations. Beides steht unter der Mozilla Public License 2.0: " +
            "https://mozilla.org/MPL/2.0/. Quelltext: https://github.com/browsermt/bergamot-translator"
    override val state = MutableStateFlow<PackState>(PackState.Unknown)

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val preparing = Mutex()
    private val using = Mutex()
    private var engine: BergamotWebView? = null

    /** Liegt nur während des Starts auf dem Gerät. Ist die Datei beim nächsten Mal noch da, hat der Start die App beendet. */
    private val starting = File(context.noBackupFilesDir, "uebersetzer-startet")

    private class WifiLost : IOException()

    override suspend fun prepare(languages: Set<String>, allowMobileData: Boolean) = preparing.withLock {
        if (!isWebViewRecentEnough()) {
            state.value = PackState.Unsupported
            return@withLock
        }
        if (starting.exists()) {
            state.value = PackState.Failed("Der Übersetzer hat die App beim letzten Start beendet.")
            return@withLock
        }
        val pairs = languages.flatMapTo(HashSet()) { ModelFile.route(it).orEmpty() }
        val needed = catalog.filter { it.pair in pairs }
        val total = needed.filterNot(store::isPresent).sumOf { it.downloadBytes }
        var failures = 0
        try {
            while (true) {
                val missing = needed.filterNot(store::isPresent)
                if (missing.isEmpty()) break
                val open = missing.sumOf { it.downloadBytes }
                if (!allowMobileData && !unmeteredAvailable()) {
                    state.value = PackState.WaitingForWifi(open)
                    awaitUnmeteredNetwork()
                }
                state.value = PackState.Downloading(total - open, total)
                try {
                    store.download(missing.first()) { bytes ->
                        if (onProgress(total - open + bytes, total, allowMobileData)) failures = 0
                    }
                } catch (_: WifiLost) {
                    // Die Schleife wartet wieder auf WLAN.
                } catch (e: IOException) {
                    // Kurze Aussetzer überbrücken. Der nächste Versuch macht dort weiter, wo dieser aufgehört hat.
                    if (++failures > MAX_FAILURES) throw e
                    delay(failures * 3_000L)
                }
            }
            state.value = PackState.Ready
        } catch (e: CancellationException) {
            state.value = PackState.Missing
            throw e
        } catch (e: Exception) {
            state.value = PackState.Failed("Die Sprachpakete ließen sich nicht laden (${e.message ?: e.javaClass.simpleName}).")
        }
    }

    /** Höchstens einmal je halbes Megabyte, sonst zeichnet sich die Anzeige ständig neu. */
    private fun onProgress(done: Long, total: Long, allowMobileData: Boolean): Boolean {
        val shown = (state.value as? PackState.Downloading)?.doneBytes ?: 0
        if (done - shown < 500_000) return false
        if (!allowMobileData && !unmeteredAvailable()) throw WifiLost()
        state.value = PackState.Downloading(done, total)
        return true
    }

    /**
     * Fragt genau dasselbe ab, worauf [awaitUnmeteredNetwork] wartet. Das aktive Netz allein genügt nicht:
     * Mit VPN gilt es oft als kostenpflichtig, obwohl WLAN da ist.
     */
    @Suppress("DEPRECATION")
    private fun unmeteredAvailable() = connectivity.allNetworks.any { network ->
        val c = connectivity.getNetworkCapabilities(network)
        c != null && NEEDED.all(c::hasCapability)
    }

    private suspend fun awaitUnmeteredNetwork() = suspendCancellableCoroutine { continuation ->
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var found = false

            @Synchronized override fun onAvailable(network: Network) {
                if (found) return
                found = true
                unregister(this)
                continuation.resume(Unit)
            }
        }
        val request = NetworkRequest.Builder().apply { NEEDED.forEach(::addCapability) }.build()
        connectivity.registerNetworkCallback(request, callback)
        continuation.invokeOnCancellation { unregister(callback) }
    }

    private fun unregister(callback: ConnectivityManager.NetworkCallback) {
        try { connectivity.unregisterNetworkCallback(callback) } catch (_: IllegalArgumentException) { /* schon abgemeldet */ }
    }

    override fun retry() { starting.delete() }

    override suspend fun translate(text: String, from: String): String = using.withLock {
        val route = requireNotNull(ModelFile.route(from)) { "Für die Sprache $from gibt es kein Sprachpaket" }
        try {
            running().translate(text, route).also { starting.delete() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: TranslatorUnavailable) {
            throw e
        } catch (_: Exception) {
            // Android darf die Umgebung bei Speichermangel beenden. Dann einmal neu starten.
            release()
            val fresh = running()
            try {
                fresh.translate(text, route).also { starting.delete() }
            } catch (e: IOException) {
                // Stirbt die Umgebung gleich wieder, hilft es nicht, sie für jede Meldung neu zu starten.
                if (fresh.closed) throw unavailable(e) else throw e
            }
        }
    }

    private suspend fun running(): BergamotWebView = engine?.takeUnless { it.closed } ?: try {
        starting.createNewFile()
        BergamotWebView.start(context) { path ->
            if ('/' in path) catalog.find { "${it.pair}/${it.name}" == path }?.let { store.file(it).inputStream() }
            else context.assets.open("bergamot/$path")
        }.also { engine = it }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw unavailable(e)
    }

    private fun unavailable(e: Exception): TranslatorUnavailable {
        starting.delete()
        state.value = PackState.Failed("Der Übersetzer startet nicht (${e.message ?: e.javaClass.simpleName}).")
        return TranslatorUnavailable(e)
    }

    /** Das Programm braucht WebAssembly mit SIMD, das gibt es seit Version 91. */
    private fun isWebViewRecentEnough(): Boolean {
        val version = WebView.getCurrentWebViewPackage()?.versionName ?: return false
        return (version.substringBefore('.').toIntOrNull() ?: return true) >= 91
    }

    override fun release() {
        engine?.close()
        engine = null
        starting.delete()
    }

    private companion object {
        const val MAX_FAILURES = 5
        val NEEDED = listOf(
            NetworkCapabilities.NET_CAPABILITY_INTERNET, NetworkCapabilities.NET_CAPABILITY_VALIDATED, NetworkCapabilities.NET_CAPABILITY_NOT_METERED,
        )
    }
}
