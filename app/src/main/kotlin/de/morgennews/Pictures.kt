package de.morgennews

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import de.morgennews.data.PictureMode
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Lädt Bilder und hebt sie für die Ausgabe ohne Internet auf. Ist der Speicher voll, fallen die am längsten ungenutzten weg. */
object Pictures : SingletonImageLoader.Factory {
    const val MAX_BYTES = 150L * 1024 * 1024

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .diskCache { DiskCache.Builder().directory(context.cacheDir.resolve("bilder")).maxSizeBytes(MAX_BYTES).build() }
        .crossfade(true)
        .build()

    /** Holt Bilder schon vor dem Lesen, aber nicht über Mobilfunk. */
    fun prefetch(context: Context, urls: Collection<String>, mode: PictureMode) {
        if (mode == PictureMode.NEVER || isMetered(context)) return
        val loader = SingletonImageLoader.get(context)
        for (url in urls) loader.enqueue(request(context, url))
    }

    /** Wie [prefetch], wartet aber, bis alle Bilder da sind. Für den Abruf im Hintergrund. */
    suspend fun load(context: Context, urls: Collection<String>, mode: PictureMode) {
        if (mode == PictureMode.NEVER || isMetered(context)) return
        val loader = SingletonImageLoader.get(context)
        urls.chunked(6).forEach { some -> coroutineScope { some.forEach { launch { loader.execute(request(context, it)) } } } }
    }

    /** Ob die Verbindung gerade Datenvolumen kostet. Ohne Verbindung ebenfalls `true`. */
    fun metered(context: Context): Flow<Boolean> = callbackFlow {
        trySend(isMetered(context))
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
            }
            override fun onLost(network: Network) { trySend(true) }
        }
        manager?.registerDefaultNetworkCallback(callback)
        awaitClose { manager?.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    private fun isMetered(context: Context) = context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false
    private fun request(context: Context, url: String) = ImageRequest.Builder(context).data(url).size(64).memoryCachePolicy(CachePolicy.DISABLED).build()
}
