package de.morgennews

import de.morgennews.translation.LanguagePack
import de.morgennews.translation.PackState
import kotlinx.coroutines.flow.MutableStateFlow

class FakeLanguagePack(var result: PackState = PackState.Ready, var translation: suspend (String) -> String = { "[$it]" }) : LanguagePack {
    override val credit = "powered by Google Translate"
    override val legalNotice = "Pflichthinweis"
    override val state = MutableStateFlow<PackState>(PackState.Unknown)
    val requested = mutableListOf<String>()
    val prepared = mutableListOf<Boolean>()
    /** Wahr, sobald ein Durchlauf zu Ende ist. */
    @Volatile var released = false
    var language: String? = "en"

    override suspend fun prepare(languages: Set<String>, allowMobileData: Boolean) {
        prepared += allowMobileData
        state.value = if (allowMobileData) PackState.Ready else result
    }
    override suspend fun detectLanguage(text: String) = language
    override fun release() { released = true }
    override suspend fun translate(text: String, from: String): String {
        requested += text
        return translation(text)
    }
}
