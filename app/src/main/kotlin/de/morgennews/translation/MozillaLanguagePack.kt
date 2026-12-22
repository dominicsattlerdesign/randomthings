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

    private class WifiLost : IOException()

    override suspend fun prepare(languages: Set<String>, allowMobileData: Boolean) = preparing.withLock {
        if (!isWebViewRecentEnough()) {
            state.value = PackState.Unsupported
            return@withLock
        }
        val pairs = languages.flatMapTo(HashSet()) { ModelFile.route(it).orEmpty() }
        val needed = catalog.filter { it.pair in pairs }
        val total = needed.filterNot(store::isPresent).sumOf { it.downloadBytes }
        try {
            while (true) {
                val missing = needed.filterNot(store::isPresent)
                if (missing.isEmpty()) break
                val open = missing.sumOf { it.downloadBytes }
                if (!allowMobileData && connectivity.isActiveNetworkMetered) {
                    state.value = PackState.WaitingForWifi(open)
                    awaitUnmeteredNetwork()
                }
                state.value = PackState.Downloading(total - open, total)
                try {
                    store.download(missing.first()) { bytes -> onProgress(total - open + bytes, total, allowMobileData) }
                } catch (_: WifiLost) {
                    // Die Schleife wartet wieder auf WLAN.
                }
            }
            state.value = PackState.Ready
        } catch (e: CancellationException) {
            state.value = PackState.Missing
            throw e
        } catch (_: Exception) {
            state.value = PackState.Failed
        }
    }

    /** Höchstens einmal je halbes Megabyte, sonst zeichnet sich die Anzeige ständig neu. */
    private fun onProgress(done: Long, total: Long, allowMobileData: Boolean) {
        val shown = (state.value as? PackState.Downloading)?.doneBytes ?: 0
        if (done - shown < 500_000) return
        if (!allowMobileData && connectivity.isActiveNetworkMetered) throw WifiLost()
        state.value = PackState.Downloading(done, total)
    }

    private suspend fun awaitUnmeteredNetwork() = suspendCancellableCoroutine { continuation ->
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var found = false

            @Synchronized override fun onAvailable(network: Network) {
                if (found) return
                found = true
                connectivity.unregisterNetworkCallback(this)
                continuation.resume(Unit)
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED).build()
        connectivity.registerNetworkCallback(request, callback)
        continuation.invokeOnCancellation {
            try { connectivity.unregisterNetworkCallback(callback) } catch (_: IllegalArgumentException) { /* schon abgemeldet */ }
        }
    }

    override suspend fun translate(text: String, from: String): String = using.withLock {
        val route = requireNotNull(ModelFile.route(from)) { "Für die Sprache $from gibt es kein Sprachpaket" }
        try {
            running().translate(text, route)
        } catch (e: CancellationException) {
            throw e
        } catch (e: TranslatorUnavailable) {
            throw e
        } catch (_: Exception) {
            // Android darf die Umgebung bei Speichermangel beenden. Dann einmal neu starten.
            release()
            running().translate(text, route)
        }
    }

    private suspend fun running(): BergamotWebView = engine?.takeUnless { it.closed } ?: try {
        BergamotWebView.start(context) { path ->
            if ('/' in path) catalog.find { "${it.pair}/${it.name}" == path }?.let { store.file(it).inputStream() }
            else context.assets.open("bergamot/$path")
        }.also { engine = it }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        state.value = PackState.Failed
        throw TranslatorUnavailable(e)
    }

    /** Das Programm braucht WebAssembly mit SIMD, das gibt es seit Version 91. */
    private fun isWebViewRecentEnough(): Boolean {
        val version = WebView.getCurrentWebViewPackage()?.versionName ?: return false
        return (version.substringBefore('.').toIntOrNull() ?: return true) >= 91
    }

    override fun release() {
        engine?.close()
        engine = null
    }
}
