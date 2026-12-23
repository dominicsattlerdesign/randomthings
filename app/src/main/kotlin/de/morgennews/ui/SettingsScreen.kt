package de.morgennews.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.morgennews.R
import de.morgennews.core.FocusStrength
import de.morgennews.core.FocusTopic
import de.morgennews.core.Keyword
import de.morgennews.core.Lean
import de.morgennews.core.MorningSettings
import de.morgennews.core.Ranking
import de.morgennews.core.Section
import de.morgennews.core.Source
import de.morgennews.data.FeedState
import de.morgennews.data.FontSize
import de.morgennews.data.Look
import de.morgennews.data.PictureMode
import de.morgennews.data.SectionPlan
import de.morgennews.data.Selection
import de.morgennews.widget.NewsWidget

private enum class SettingsPage(val title: String) {
    MORNING("Am Morgen"), SECTIONS("Sparten"), FOCUS("Schwerpunkte und Vorlieben"), KEYWORDS("Schlüsselwörter"), LOOK("Schrift, Bilder, Ergebnisse"), SOURCES("Quellen"), TRANSLATION("Übersetzung"),
}

/** Übersicht der Einstellungen. Jeder Punkt öffnet eine eigene Seite, die Zurück-Taste führt hierher. */
@Composable
fun SettingsScreen(viewModel: NewsViewModel) {
    // Erst zeigen, wenn alles gelesen ist. Sonst sprängen die Schalter beim Öffnen um.
    val morning = viewModel.morning.collectAsStateWithLifecycle().value ?: return
    val plan = viewModel.sections.collectAsStateWithLifecycle().value ?: return
    val selection = viewModel.selection.collectAsStateWithLifecycle().value ?: return
    val look = viewModel.look.collectAsStateWithLifecycle().value ?: return
    var page by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    BackHandler(enabled = page != null) { page = null }
    val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val open = page
    if (open == null) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            ScreenTitle("Einstellungen")
            for (entry in SettingsPage.entries) {
                Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { page = entry }.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text(entry.title, style = MaterialTheme.typography.titleMedium)
                    Quiet(summary(entry, morning, plan, selection, look))
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
            val weather by viewModel.showWeather.collectAsStateWithLifecycle()
            SwitchRow("Wetter auf der Startseite", "Nur für heute. Den ungefähren Standort fragt die App nur ab, während du sie benutzt.", weather, viewModel::setWeather)
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            PinWidget()
            Quiet("Alle Einstellungen bleiben auf diesem Gerät.", Modifier.padding(16.dp))
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Zurück") { back?.onBackPressed() }.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_back), contentDescription = "Zurück")
            Text(open.title, Modifier.padding(start = 12.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        }
        when (open) {
            SettingsPage.MORNING -> Scrolling { MorningOptions(viewModel, morning, Section.GOOD_NEWS in plan.hidden) }
            SettingsPage.SECTIONS -> Scrolling { SectionOptions(plan, viewModel::setSections) }
            SettingsPage.FOCUS -> Scrolling { FocusOptions(viewModel, selection) }
            SettingsPage.KEYWORDS -> Scrolling { KeywordOptions(selection, viewModel::setKeyword) }
            SettingsPage.LOOK -> Scrolling { LookOptions(viewModel, look) }
            SettingsPage.SOURCES -> SourceOptions(viewModel, selection)
            SettingsPage.TRANSLATION -> Scrolling { TranslationInfo(viewModel) }
        }
    }
}

/** Bietet das Widget an, wo der Startbildschirm das Hinzufügen aus einer App heraus erlaubt. */
@Composable
private fun PinWidget() {
    val context = LocalContext.current
    val manager = remember(context) { AppWidgetManager.getInstance(context)?.takeIf { it.isRequestPinAppWidgetSupported } } ?: return
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { manager.requestPinAppWidget(ComponentName(context, NewsWidget::class.java), null, null) }.padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text("Widget hinzufügen", style = MaterialTheme.typography.titleMedium)
        Quiet("Drei Schlagzeilen auf dem Startbildschirm, umschaltbar auf „Only Good News“")
    }
}

private fun summary(page: SettingsPage, morning: MorningSettings, plan: SectionPlan, selection: Selection, look: Look): String = when (page) {
    SettingsPage.MORNING -> if (!morning.enabled) "Benachrichtigung ausgeschaltet" else "${Formats.clock(morning.weekday)} Uhr, am Wochenende ${Formats.clock(morning.weekend)} Uhr"
    SettingsPage.SECTIONS -> if (plan.hidden.isEmpty()) "Reihenfolge ändern, ausblenden" else "Ausgeblendet: " + plan.order.filter { it in plan.hidden }.joinToString { it.title }
    SettingsPage.FOCUS -> "Hervorhebung ${selection.ranking.focusStrength.label} · ${selection.ranking.topics.map { it.name }.distinct().size} Themen"
    SettingsPage.KEYWORDS -> selection.ranking.run { if (always.isEmpty() && never.isEmpty()) "Immer oder nie sehen" else "${always.size} immer, ${never.size} nie" }
    SettingsPage.LOOK -> "Schrift: ${look.font.label} · Bilder: ${look.pictures.label}"
    SettingsPage.SOURCES -> "Zustand, ein- und ausschalten, eigene hinzufügen"
    SettingsPage.TRANSLATION -> "Wie die App übersetzt"
}

@Composable
private fun Scrolling(content: @Composable () -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) { content() }

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Subtitle(text: String) = Text(text, Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)

@Composable
private fun SectionOptions(plan: SectionPlan, onChange: (SectionPlan) -> Unit) {
    Quiet("Diese Reihenfolge gilt im Menü und auf der Startseite. Ausgeblendete Sparten fehlen auch dort und in der Benachrichtigung. „Heute“ steht immer vorn.", Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    val sections = plan.order - Section.HEUTE
    sections.forEachIndexed { index, section ->
        val shown = section !in plan.hidden
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(section.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = if (shown) section.accent else MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(onClick = { onChange(plan.move(section, -1)) }, enabled = index > 0) { Icon(painterResource(R.drawable.ic_up), contentDescription = "${section.title} nach oben") }
            IconButton(onClick = { onChange(plan.move(section, 1)) }, enabled = index < sections.lastIndex) { Icon(painterResource(R.drawable.ic_down), contentDescription = "${section.title} nach unten") }
            Switch(shown, onCheckedChange = { on -> onChange(plan.copy(hidden = if (on) plan.hidden - section else plan.hidden + section)) }, Modifier.semantics { contentDescription = "${section.title} anzeigen" })
        }
    }
    if (plan != SectionPlan()) TextButton(onClick = { onChange(SectionPlan()) }, Modifier.padding(4.dp)) { Text("Ursprüngliche Reihenfolge, alles zeigen") }
}

@Composable
private fun FocusOptions(viewModel: NewsViewModel, selection: Selection) {
    val strength = selection.ranking.focusStrength
    val topics = selection.ranking.topics
    // -1 steht für ein neues Thema.
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var resetting by rememberSaveable { mutableStateOf<String?>(null) }
    editing?.let { index ->
        TopicEditor(topics.getOrNull(index), onClose = { editing = null }) { changed ->
            viewModel.setTopics(if (index < 0) topics + listOfNotNull(changed) else topics.mapIndexedNotNull { i, t -> if (i == index) changed else t })
            editing = null
        }
        return
    }
    Subtitle("Hervorhebung")
    Quiet("Wie weit Meldungen zu deinen politischen Schwerpunkten nach vorn rücken.", Modifier.padding(horizontal = 16.dp))
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp)) {
        FocusStrength.entries.forEachIndexed { i, option ->
            SegmentedButton(option == strength, onClick = { viewModel.setFocusStrength(option) }, SegmentedButtonDefaults.itemShape(i, FocusStrength.entries.size)) { Text(option.label) }
        }
    }
    Quiet(
        "Immer gilt: Nichts wird deshalb ausgeblendet. Höchstens die Hälfte der ersten zehn Meldungen einer Politiksparte ist bevorzugt, mindestens zwei kommen aus Medien anderer Ausrichtung, wenn es an dem Tag welche gibt, " +
            "und was mehrere Quellen melden, wird nicht verdrängt.",
        Modifier.padding(horizontal = 16.dp),
    )
    Subtitle("Meine Themen")
    topics.forEachIndexed { index, topic ->
        Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Bearbeiten") { editing = index }.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(topic.name + if (topic.sections.isEmpty()) "" else " (${topic.sections.joinToString { it.title }})", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(topic.words.joinToString(", "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    FlowRow(Modifier.padding(horizontal = 4.dp)) {
        TextButton(onClick = { editing = -1 }) { Text("Thema hinzufügen") }
        if (topics != FocusTopic.default) TextButton(onClick = { resetting = "themen" }) { Text("Ursprüngliche Themen") }
    }
    val taste by viewModel.taste.collectAsStateWithLifecycle()
    Subtitle("Gelernt aus „Mehr davon“ und „Weniger davon“")
    if (taste.isEmpty) Quiet("Noch nichts. Beides findest du bei jeder Meldung im Menü mit den drei Punkten.", Modifier.padding(horizontal = 16.dp))
    else {
        val all = taste.sections.map { it.key.title to it.value } + taste.sources.toList() + taste.topics.map { "„${it.key}“" to it.value }
        for ((label, part) in listOf("Mehr" to all.filter { it.second > 0 }, "Weniger" to all.filter { it.second < 0 })) if (part.isNotEmpty())
            Text("$label: " + part.sortedByDescending { kotlin.math.abs(it.second) }.joinToString { it.first }, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyLarge)
        TextButton(onClick = { resetting = "vorlieben" }, Modifier.padding(horizontal = 4.dp)) { Text("Zurücksetzen") }
    }
    resetting?.let { what ->
        val topicsOnly = what == "themen"
        AlertDialog(
            onDismissRequest = { resetting = null },
            title = { Text(if (topicsOnly) "Ursprüngliche Themen?" else "Gelerntes zurücksetzen?") },
            text = { Text(if (topicsOnly) "Deine Änderungen an den Themen gehen dabei verloren." else "Die App vergisst alle Tipps auf „Mehr davon“ und „Weniger davon“.") },
            confirmButton = { TextButton(onClick = { if (topicsOnly) viewModel.setTopics(null) else viewModel.forgetVotes(); resetting = null }) { Text(if (topicsOnly) "Wiederherstellen" else "Vergessen") } },
            dismissButton = { TextButton(onClick = { resetting = null }) { Text("Abbrechen") } },
        )
    }
}

/** @param onSave bekommt `null`, wenn das Thema gelöscht werden soll */
@Composable
private fun TopicEditor(topic: FocusTopic?, onClose: () -> Unit, onSave: (FocusTopic?) -> Unit) {
    var name by rememberSaveable { mutableStateOf(topic?.name.orEmpty()) }
    var words by rememberSaveable { mutableStateOf(topic?.words?.joinToString(", ").orEmpty()) }
    var sections by remember { mutableStateOf(topic?.sections.orEmpty()) }
    // Ein Wort aus einem Buchstaben oder nur aus „*“ träfe fast alles.
    val list = words.split(',', '\n').map { it.trim() }.filter { w -> w.count(Char::isLetterOrDigit) >= 2 }.distinct()
    BackHandler(onBack = onClose)
    Subtitle(if (topic == null) "Neues Thema" else "Thema bearbeiten")
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(name, onValueChange = { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        OutlinedTextField(words, onValueChange = { words = it }, Modifier.fillMaxWidth(), label = { Text("Suchwörter, mit Komma getrennt") })
        Quiet("Groß- und Kleinschreibung zählt. Ein * steht für beliebige weitere Buchstaben: „Miet*“ findet „Mieten“ und „Mietpreis“.")
        Text("Gilt in", fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CheckChip("allen Politiksparten", sections.isEmpty()) { sections = emptySet() }
            for (s in Ranking.POLITICS) CheckChip(s.title, s in sections) { sections = if (s in sections) sections - s else sections + s }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSave(FocusTopic(name.trim(), sections, list)) }, enabled = name.isNotBlank() && list.isNotEmpty()) { Text("Speichern") }
            TextButton(onClick = onClose) { Text("Abbrechen") }
            if (topic != null) TextButton(onClick = { onSave(null) }) { Text("Löschen") }
        }
    }
}

@Composable
private fun KeywordOptions(selection: Selection, onChange: (Keyword, Boolean?) -> Unit) {
    KeywordList("Immer sehen", "Steht weiter vorn und fällt nie wegen Platz oder Alter heraus, solange die App die Meldung speichert.", selection.ranking.always, { onChange(it, true) }, { onChange(it, null) })
    KeywordList("Nie sehen", "Verschwindet überall, auch wenn das Wort nur im Anriss steht. Gemerktes bleibt.", selection.ranking.never, { onChange(it, false) }, { onChange(it, null) })
    Quiet("Groß- und Kleinschreibung zählt nicht. Ein * steht für beliebige weitere Buchstaben: „Krypto*“ findet „Kryptowährung“.", Modifier.padding(16.dp))
}

@Composable
private fun KeywordList(title: String, explanation: String, words: List<Keyword>, onAdd: (Keyword) -> Unit, onRemove: (Keyword) -> Unit) {
    var input by rememberSaveable(title) { mutableStateOf("") }
    val word = Keyword.of(input)
    fun add() { word?.let { onAdd(it); input = "" } }
    Subtitle(title)
    Quiet(explanation, Modifier.padding(horizontal = 16.dp))
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            input, onValueChange = { input = it.take(60) }, Modifier.weight(1f), label = { Text("$title: neues Wort") }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { add() },
        )
        TextButton(onClick = ::add, Modifier.semantics { contentDescription = "Hinzufügen zu $title" }, enabled = word != null) { Text("Hinzufügen") }
    }
    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (w in words) InputChip(false, onClick = { onRemove(w) }, label = { Text(w.text) }, trailingIcon = { Text("✕", Modifier.semantics { contentDescription = "Entfernen" }) })
    }
}

@Composable
private fun LookOptions(viewModel: NewsViewModel, look: Look) {
    val hideResults by viewModel.hideResults.collectAsStateWithLifecycle()
    Subtitle("Schriftgröße")
    for (size in FontSize.entries) Choice(size.label, null, size == look.font) { viewModel.setLook(look.copy(font = size)) }
    PaperCard(Modifier.padding(top = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("So sieht eine Überschrift aus", style = MaterialTheme.typography.titleMedium)
            Text("Und so der Anriss darunter. Die Größe gilt zusätzlich zu der, die auf dem Handy eingestellt ist.", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Subtitle("Bilder")
    for (mode in PictureMode.entries) Choice(
        mode.label,
        when (mode) {
            PictureMode.ALWAYS -> "Beim Lesen auch über Mobilfunk. Vorab für unterwegs nur im WLAN."
            PictureMode.WIFI -> "Unterwegs erscheinen die Bilder, die schon auf dem Handy liegen."
            PictureMode.NEVER -> "Nur Text, das spart am meisten Daten."
        },
        mode == look.pictures,
    ) { viewModel.setLook(look.copy(pictures = mode)) }
    Subtitle("Sport")
    SwitchRow(
        "Ergebnisse verbergen",
        "Verdeckt bei NBA und Fußball Spielstände, verräterische Überschriften und Bilder, bis du sie antippst. So kannst du Zusammenfassungen ansehen, ohne das Ergebnis zu kennen.",
        hideResults, viewModel::setHideResults,
    )
}

@Composable
private fun Choice(title: String, explanation: String?, on: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(on, onClick = null)
        Column(Modifier.padding(start = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            explanation?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** Zeigt pro Quelle, ob sie funktioniert. Gestörte Quellen stehen oben, ausgeschaltete unten. */
@Composable
private fun SourceOptions(viewModel: NewsViewModel, selection: Selection) {
    val states by viewModel.feedStates.collectAsStateWithLifecycle()
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val own by viewModel.ownSources.collectAsStateWithLifecycle()
    val voices by viewModel.voices.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    if (adding) AddSourceDialog(viewModel) { adding = false }
    sources.find { it.url == chosen }?.let { source ->
        SourceDialog(source, status(source, states[source.url], source.url !in selection.disabled), viewModel::setLean, if (own.any { it.url == source.url }) viewModel::removeSource else null) { chosen = null }
    }
    val sorted = sources.sortedWith(compareBy({ it.url in selection.disabled }, { states[it.url]?.error == null }, { it.name.lowercase() }))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "kopf") {
            val active = sources.filter { it.url !in selection.disabled }
            val working = active.count { states[it.url]?.let { s -> s.lastSuccess != null && s.error == null } == true }
            Text("$working von ${active.size} eingeschalteten Quellen funktionieren", Modifier.padding(horizontal = 16.dp))
            Quiet("Tippe auf eine Quelle, um ihre Ausrichtung zu ändern. Ausgeschaltete ruft die App nicht mehr ab, und ihre Meldungen verschwinden. Gemerktes bleibt.", Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            TextButton(onClick = { adding = true }, Modifier.padding(horizontal = 4.dp)) { Text("Eigene Quelle hinzufügen") }
        }
        if (voices.isNotEmpty()) item(key = "stimmen") { Subtitle("Deine Stimmen in „Tiefgang“") }
        items(voices, key = { it.id }) { voice ->
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(voice.id.substringAfter(':'), fontWeight = FontWeight.SemiBold)
                    Text(if (voice.muted) "Stummgeschaltet" else "Du folgst", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { viewModel.chooseVoice(voice.id, null) }) { Text("Aufheben") }
            }
        }
        if (voices.isNotEmpty()) item(key = "alle") { Subtitle("Alle Quellen") }
        items(sorted, key = { it.url }) { source ->
            val on = source.url !in selection.disabled
            Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Quelle bearbeiten") { chosen = source.url }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(source.name + if (source.isVideo) " (YouTube)" else "", fontWeight = FontWeight.SemiBold)
                    Text(
                        source.sections.joinToString { it.title } + if (source.lean == Lean.KEINE) "" else " · ${source.lean.label}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(status(source, states[source.url], on), style = MaterialTheme.typography.bodySmall)
                }
                Switch(on, onCheckedChange = { viewModel.setSourceEnabled(source.url, it) }, Modifier.semantics { contentDescription = "${source.name} benutzen" })
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun SourceDialog(source: Source, status: String, onLean: (String, Lean) -> Unit, onRemove: ((String) -> Unit)?, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(source.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(status, style = MaterialTheme.typography.bodySmall)
                Text("Ausrichtung", fontWeight = FontWeight.SemiBold)
                Text("Eine grobe Einschätzung, die du ändern kannst. Sie sagt nichts über einzelne Artikel. Die App braucht sie, damit verschiedene Haltungen vorn stehen.", style = MaterialTheme.typography.bodySmall)
                LeanChoice(source.lean) { onLean(source.url, it) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Fertig") } },
        dismissButton = onRemove?.let { remove -> { TextButton(onClick = { remove(source.url); onClose() }) { Text("Quelle entfernen") } } },
    )
}

@Composable
private fun TranslationInfo(viewModel: NewsViewModel) {
    Text(
        "Fremdsprachige Meldungen übersetzt ein Programm von Mozilla auf deinem Gerät. Es hat keinen Zugriff auf das Internet. " +
            "Nur die Sprachpakete werden einmalig heruntergeladen.",
        Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyLarge,
    )
    Text(viewModel.translationNotice, Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun status(source: Source, state: FeedState?, enabled: Boolean): String {
    val success = state?.lastSuccess?.let(Formats::moment)
    return when {
        !enabled -> "Ausgeschaltet"
        state == null -> "Noch nicht abgerufen"
        state.error != null -> "Gestört: ${state.error}" + when {
            success != null -> " · zuletzt erfolgreich $success"
            !source.confirmed -> " · Adresse war noch nie bestätigt"
            else -> ""
        }
        else -> "Funktioniert · $success · ${state.itemCount} Einträge"
    }
}
