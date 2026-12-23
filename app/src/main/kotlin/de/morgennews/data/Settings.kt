package de.morgennews.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import de.morgennews.core.Briefing
import de.morgennews.core.Cover
import de.morgennews.core.FocusStrength
import de.morgennews.core.FocusTopic
import de.morgennews.core.Headline
import de.morgennews.core.Keyword
import de.morgennews.core.Lean
import de.morgennews.core.MorningSettings
import de.morgennews.core.RankingSettings
import de.morgennews.core.Section
import de.morgennews.core.WidgetContent
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Was die Auswahl der Meldungen bestimmt. Gelerntes aus „Mehr davon“ steht in der Datenbank. */
data class Selection(
    val ranking: RankingSettings = RankingSettings(),
    /** Vom Nutzer geänderte Ausrichtungen und ausgeschaltete Quellen, jeweils nach Adresse des Feeds. */
    val leans: Map<String, Lean> = emptyMap(),
    val disabled: Set<String> = emptySet(),
)

/** Alle Sparten in der gewählten Reihenfolge. „Heute“ steht immer vorn und ist immer sichtbar. */
data class SectionPlan(val order: List<Section> = Section.entries, val hidden: Set<Section> = emptySet()) {
    val visible: List<Section> get() = order.filter { it !in hidden }

    /** Tauscht den Platz mit der Nachbarin. */
    fun move(section: Section, by: Int): SectionPlan {
        val from = order.indexOf(section)
        val to = from + by
        if (from < 1 || to !in 1..order.lastIndex) return this
        return copy(order = order.toMutableList().apply { add(to, removeAt(from)) })
    }

    companion object {
        fun of(order: List<Section>, hidden: Set<Section>) =
            SectionPlan((listOf(Section.HEUTE) + order + Section.entries).distinct(), hidden - Section.HEUTE)
    }
}

enum class PictureMode(val id: String, val label: String) { ALWAYS("immer", "Immer"), WIFI("wlan", "Nur im WLAN"), NEVER("nie", "Nie") }
enum class FontSize(val id: String, val label: String, val scale: Float) {
    SMALL("klein", "Klein", 0.9f), NORMAL("normal", "Normal", 1f), LARGE("gross", "Groß", 1.15f), HUGE("sehr_gross", "Sehr groß", 1.35f)
}
data class Look(val pictures: PictureMode = PictureMode.ALWAYS, val font: FontSize = FontSize.NORMAL)

/** Alles, wovon das Aussehen der Widgets abhängt. */
data class WidgetState(
    /** `null`, solange noch keine Ausgabe bereitliegt */
    val content: WidgetContent?, val hideResults: Boolean, val goodNewsHidden: Boolean, val scale: Float,
    /** Die Widgets, die auf „Only Good News“ stehen. */
    val good: Set<Int>,
)

/** Kleine Einstellungen und Zustände. Bleibt auf dem Gerät. */
class Settings(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("einstellungen") })

    /** Welche Meldungen beim letzten Besuch einer Sparte dort standen, als kurze Prüfwerte. */
    val visited: Flow<Map<Section, Set<String>>> = store.data.map { data -> Section.entries.associateWith { data[key(it)].orEmpty() } }

    suspend fun markVisited(section: Section, ids: Collection<String>) {
        store.edit { it[key(section)] = ids.mapTo(HashSet(), ::fingerprint) }
    }

    /** „Ergebnisse verbergen“ */
    val hideResults: Flow<Boolean> = store.data.map { it[HIDE_RESULTS] ?: false }

    suspend fun setHideResults(hide: Boolean) {
        store.edit { it[HIDE_RESULTS] = hide }
    }

    /** Wetter auf der Startseite. `null`, solange der Nutzer nicht gefragt wurde. */
    val weather: Flow<Boolean?> = store.data.map { it[WEATHER] }.distinctUntilChanged()

    suspend fun setWeather(show: Boolean) {
        store.edit { it[WEATHER] = show }
    }

    /** Uhrzeiten und Inhalt der Morgenausgabe */
    val morning: Flow<MorningSettings> = store.data.map { data ->
        val standard = MorningSettings()
        MorningSettings(
            data[MORNING] ?: standard.enabled,
            data[WEEKDAY]?.let { LocalTime.ofSecondOfDay(it * 60L) } ?: standard.weekday,
            data[WEEKEND]?.let { LocalTime.ofSecondOfDay(it * 60L) } ?: standard.weekend,
            // Ist die Sparte ausgeblendet, käme sonst eine leere Benachrichtigung.
            (data[ONLY_GOOD] ?: standard.onlyGoodNews) && Section.GOOD_NEWS !in hidden(data),
        )
    }.distinctUntilChanged()

    suspend fun setMorning(morning: MorningSettings) {
        store.edit {
            it[MORNING] = morning.enabled
            it[WEEKDAY] = morning.weekday.toSecondOfDay() / 60
            it[WEEKEND] = morning.weekend.toSecondOfDay() / 60
            it[ONLY_GOOD] = morning.onlyGoodNews
        }
    }

    val sections: Flow<SectionPlan> = store.data.map { data ->
        SectionPlan.of(data[SECTION_ORDER].orEmpty().split(',').mapNotNull(Section::of), hidden(data))
    }.distinctUntilChanged()

    private fun hidden(data: Preferences) = data[HIDDEN_SECTIONS].orEmpty().mapNotNullTo(HashSet<Section>(), Section::of) - Section.HEUTE

    suspend fun setSections(plan: SectionPlan) {
        store.edit { data ->
            data[SECTION_ORDER] = plan.order.joinToString(",") { it.id }
            data[HIDDEN_SECTIONS] = plan.hidden.mapTo(HashSet()) { it.id }
        }
    }

    val look: Flow<Look> = store.data.map { data ->
        Look(PictureMode.entries.find { it.id == data[PICTURES] } ?: PictureMode.ALWAYS, FontSize.entries.find { it.id == data[FONT] } ?: FontSize.NORMAL)
    }.distinctUntilChanged()

    suspend fun setLook(look: Look) {
        store.edit { it[PICTURES] = look.pictures.id; it[FONT] = look.font.id }
    }

    val selection: Flow<Selection> = store.data.map { data ->
        Selection(
            RankingSettings(
                focusStrength = FocusStrength.entries.find { it.name == data[FOCUS] } ?: FocusStrength.LEICHT,
                topics = data[TOPICS]?.let(::readTopics) ?: FocusTopic.default,
                always = data[ALWAYS].orEmpty().sorted().map(::Keyword), never = data[NEVER].orEmpty().sorted().map(::Keyword), hidden = hidden(data),
            ),
            data[LEANS].orEmpty().associate { it.substringAfter('|') to Lean.of(it.substringBefore('|')) }, data[DISABLED].orEmpty(),
        )
    }.distinctUntilChanged()

    suspend fun setFocusStrength(strength: FocusStrength) {
        store.edit { it[FOCUS] = strength.name }
    }

    /** @param topics `null` stellt die mitgelieferten Themen wieder her */
    suspend fun setTopics(topics: List<FocusTopic>?) {
        store.edit { data ->
            if (topics == null) data -= TOPICS
            else data[TOPICS] = topics.joinToString("\n") { t -> listOf(t.name, t.sections.joinToString(",") { it.id }, t.words.joinToString(",")).joinToString("\t") { it.replace(Regex("[\t\n]"), " ") } }
        }
    }

    private fun readTopics(text: String) = text.lines().map { it.split('\t') }.filter { it.size == 3 }
        .map { (name, sections, words) -> FocusTopic(name, sections.split(',').mapNotNullTo(LinkedHashSet(), Section::of), words.split(',')) }

    /** Ein Wort steht nur in einer der beiden Listen. @param always `null` löscht es */
    suspend fun setKeyword(word: Keyword, always: Boolean?) {
        store.edit { data ->
            for ((key, here) in listOf(ALWAYS to true, NEVER to false)) {
                val others = data[key].orEmpty().filterNotTo(HashSet()) { it.equals(word.text, ignoreCase = true) }
                data[key] = if (always == here) others + word.text else others
            }
        }
    }

    suspend fun setLean(url: String, lean: Lean) {
        store.edit { data -> data[LEANS] = data[LEANS].orEmpty().filterNotTo(HashSet()) { it.substringAfter('|') == url } + "${lean.id}|$url" }
    }

    suspend fun setEnabled(url: String, enabled: Boolean) {
        store.edit { it[DISABLED] = if (enabled) it[DISABLED].orEmpty() - url else it[DISABLED].orEmpty() + url }
    }

    /** Vergisst alles zu einer entfernten Quelle. */
    suspend fun forget(url: String) {
        store.edit { data ->
            data[LEANS] = data[LEANS].orEmpty().filterNotTo(HashSet()) { it.substringAfter('|') == url }
            data[DISABLED] = data[DISABLED].orEmpty() - url
        }
    }

    /** Eine gezeigte Morgenausgabe: wann sie kommen sollte und wann sie kam. */
    data class Delivery(val planned: Long, val shown: Long)

    /** Die letzten Benachrichtigungen, neueste zuerst. */
    val deliveries: Flow<List<Delivery>> = store.data.map { data ->
        data[DELIVERIES].orEmpty().map { Delivery(it.substringBefore('|').toLong(), it.substringAfter('|').toLong()) }.sortedByDescending { it.shown }
    }

    suspend fun addDelivery(planned: Long, shown: Long) {
        store.edit { data -> data[DELIVERIES] = (data[DELIVERIES].orEmpty() + "$planned|$shown").sortedByDescending { it.substringAfter('|').toLong() }.take(5).toSet() }
    }

    /** Der Text der nächsten Benachrichtigung, fertig nach dem Abruf. Er gilt nur, solange die Einstellungen dieselben sind. */
    suspend fun prepare(briefing: Briefing, onlyGoodNews: Boolean, hideResults: Boolean) {
        val lines = listOf("$onlyGoodNews|$hideResults", briefing.opens.id, briefing.title, briefing.goodNews.orEmpty()) + briefing.headlines
        store.edit { data -> data[PREPARED] = lines.joinToString("\n") { it.replace('\n', ' ') } }
    }

    suspend fun prepared(onlyGoodNews: Boolean, hideResults: Boolean): Briefing? {
        val lines = store.data.first()[PREPARED]?.split('\n')?.takeIf { it.size >= 4 && it[0] == "$onlyGoodNews|$hideResults" } ?: return null
        return Briefing(lines[2], lines.drop(4), lines[3].ifEmpty { null }, Section.of(lines[1]) ?: return null)
    }

    val widget: Flow<WidgetState> = store.data.map { data ->
        WidgetState(
            data[WIDGET]?.let(::readWidget), data[HIDE_RESULTS] ?: false, Section.GOOD_NEWS in hidden(data),
            (FontSize.entries.find { it.id == data[FONT] } ?: FontSize.NORMAL).scale, data[WIDGET_GOOD].orEmpty().mapTo(HashSet()) { it.toInt() },
        )
    }.distinctUntilChanged()

    suspend fun setWidget(content: WidgetContent) {
        fun lines(kind: String, headlines: List<Headline>) = headlines.map { h ->
            listOf(kind, h.title, h.label, h.link, h.section.id, h.cover?.title.orEmpty(), "${h.cover?.opensDirectly}").joinToString("\t") { it.replace(Regex("[\t\n]"), " ") }
        }
        val text = (listOf("${content.updated}") + lines("heute", content.today) + lines("gut", content.good)).joinToString("\n")
        // Unverändertes wird nicht geschrieben, denn beim Übersetzen kommt fast jede Sekunde eine neue Ausgabe.
        if (store.data.first()[WIDGET] != text) store.edit { it[WIDGET] = text }
    }

    private fun readWidget(text: String): WidgetContent? {
        val lines = text.split('\n').map { it.split('\t') }
        fun read(kind: String) = lines.filter { it.size == 7 && it[0] == kind }.mapNotNull { f ->
            Section.of(f[4])?.let { Headline(f[1], f[2], f[3], it, if (f[5].isEmpty()) null else Cover(f[5], f[6] == "true")) }
        }
        return lines[0][0].toLongOrNull()?.let { WidgetContent(it, read("heute"), read("gut")) }
    }

    suspend fun toggleWidget(id: Int) {
        store.edit { data -> data[WIDGET_GOOD] = data[WIDGET_GOOD].orEmpty().let { if ("$id" in it) it - "$id" else it + "$id" } }
    }

    suspend fun forgetWidgets(ids: Collection<Int>) {
        store.edit { data -> data[WIDGET_GOOD] = data[WIDGET_GOOD].orEmpty() - ids.mapTo(HashSet()) { "$it" } }
    }

    /** Ob die Erklärung zu den Erlaubnissen schon gezeigt wurde. */
    val welcomed: Flow<Boolean> = store.data.map { it[WELCOMED] ?: false }

    suspend fun setWelcomed() {
        store.edit { it[WELCOMED] = true }
    }

    private fun key(section: Section) = stringSetPreferencesKey("besucht_${section.id}")

    companion object {
        private val MORNING = booleanPreferencesKey("morgen_an")
        private val WEEKDAY = intPreferencesKey("morgen_werktag")
        private val WEEKEND = intPreferencesKey("morgen_wochenende")
        private val ONLY_GOOD = booleanPreferencesKey("morgen_nur_good_news")
        private val DELIVERIES = stringSetPreferencesKey("morgen_gezeigt")
        private val PREPARED = stringPreferencesKey("morgen_text")
        private val SECTION_ORDER = stringPreferencesKey("sparten_reihenfolge")
        private val HIDDEN_SECTIONS = stringSetPreferencesKey("sparten_ausgeblendet")
        private val PICTURES = stringPreferencesKey("bilder")
        private val FONT = stringPreferencesKey("schrift")
        private val FOCUS = stringPreferencesKey("hervorhebung")
        private val TOPICS = stringPreferencesKey("themen")
        private val ALWAYS = stringSetPreferencesKey("woerter_immer")
        private val NEVER = stringSetPreferencesKey("woerter_nie")
        private val LEANS = stringSetPreferencesKey("ausrichtungen")
        private val DISABLED = stringSetPreferencesKey("quellen_aus")
        private val WIDGET = stringPreferencesKey("widget")
        private val WIDGET_GOOD = stringSetPreferencesKey("widget_good_news")
        private val WELCOMED = booleanPreferencesKey("begruesst")
        private val WEATHER = booleanPreferencesKey("wetter")
        private val HIDE_RESULTS = booleanPreferencesKey("ergebnisse_verbergen")

        fun fingerprint(id: String): String = id.hashCode().toString(36)
    }
}
