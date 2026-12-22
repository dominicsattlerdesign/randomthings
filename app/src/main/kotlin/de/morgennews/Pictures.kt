package de.morgennews

import android.content.Context
import android.net.ConnectivityManager
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade

/** Lädt Bilder und hebt sie für die Ausgabe ohne Internet auf. Ist der Speicher voll, fallen die am längsten ungenutzten weg. */
object Pictures : SingletonImageLoader.Factory {
    const val MAX_BYTES = 150L * 1024 * 1024

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .diskCache { DiskCache.Builder().directory(context.cacheDir.resolve("bilder")).maxSizeBytes(MAX_BYTES).build() }
        .crossfade(true)
        .build()

    /** Holt Bilder schon vor dem Lesen, aber nicht über Mobilfunk. */
    fun prefetch(context: Context, urls: Collection<String>) {
        if (context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false) return
        val loader = SingletonImageLoader.get(context)
        for (url in urls) loader.enqueue(ImageRequest.Builder(context).data(url).size(64).memoryCachePolicy(CachePolicy.DISABLED).build())
    }
}
