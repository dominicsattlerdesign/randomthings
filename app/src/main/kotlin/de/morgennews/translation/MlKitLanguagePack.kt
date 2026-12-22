package de.morgennews.translation

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

/** Google ML Kit: übersetzt auf dem Gerät. Nur die Sprachpakete kommen einmalig aus dem Netz. */
class MlKitLanguagePack(context: Context) : LanguagePack {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    // Wortlaut nach https://docs.cloud.google.com/translate/attribution
    override val credit = "powered by Google Translate"
    override val legalNotice =
        "THIS SERVICE MAY CONTAIN TRANSLATIONS POWERED BY GOOGLE. GOOGLE DISCLAIMS ALL WARRANTIES RELATED TO THE TRANSLATIONS, " +
            "EXPRESS OR IMPLIED, INCLUDING ANY WARRANTIES OF ACCURACY, RELIABILITY, AND ANY IMPLIED WARRANTIES OF MERCHANTABILITY, " +
            "FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT."
    override val state = MutableStateFlow<PackState>(PackState.Unknown)

    private val preparing = Mutex()
    private val translators = mutableMapOf<String, Translator>()

    override suspend fun prepare(languages: Set<String>, allowMobileData: Boolean) = preparing.withLock {
        // Englisch steckt schon in der App.
        val needed = (languages + TranslateLanguage.GERMAN - TranslateLanguage.ENGLISH).mapNotNull(TranslateLanguage::fromLanguageTag)
        val manager = RemoteModelManager.getInstance()
        try {
            val present = manager.getDownloadedModels(TranslateRemoteModel::class.java).await().map { it.language }
            val missing = needed - present.toSet()
            val conditions = DownloadConditions.Builder().apply { if (!allowMobileData) requireWifi() }.build()
            missing.forEachIndexed { index, language ->
                val model = TranslateRemoteModel.Builder(language).build()
                if (allowMobileData) {
                    // Verwirft einen Download, der noch auf WLAN wartet.
                    manager.deleteDownloadedModel(model).await()
                } else if (connectivity.isActiveNetworkMetered) {
                    state.value = PackState.WaitingForWifi(index, missing.size)
                    awaitUnmeteredNetwork()
                }
                state.value = PackState.Downloading(index, missing.size)
                manager.download(model, conditions).await()
            }
            state.value = PackState.Ready
        } catch (e: CancellationException) {
            state.value = PackState.Missing
            throw e
        } catch (_: Exception) {
            state.value = PackState.Failed
        }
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

    override suspend fun translate(text: String, from: String): String {
        val language = requireNotNull(TranslateLanguage.fromLanguageTag(from)) { "Sprache $from wird nicht unterstützt" }
        val translator = synchronized(translators) {
            translators.getOrPut(language) {
                Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(language).setTargetLanguage(TranslateLanguage.GERMAN).build())
            }
        }
        return translator.translate(text).await()
    }

    override suspend fun detectLanguage(text: String): String? {
        val client = LanguageIdentification.getClient()
        return try {
            client.identifyLanguage(text).await().takeUnless { it == "und" }?.substringBefore('-')
        } finally {
            client.close()
        }
    }

    override fun release() = synchronized(translators) {
        translators.values.forEach { it.close() }
        translators.clear()
    }
}
