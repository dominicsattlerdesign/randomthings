package de.morgennews.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.morgennews.core.Depth
import de.morgennews.core.DepthTopic
import de.morgennews.core.Lean
import de.morgennews.core.NewsItem
import de.morgennews.core.Section
import de.morgennews.core.Story
import de.morgennews.core.Voice
import de.morgennews.data.Article
import de.morgennews.data.FoundFeed
import kotlinx.coroutines.launch

/** Hintergrund, Analysen und Interviews. Sortiert nach Tiefe und Thema, nicht nach Uhrzeit. */
@Composable
fun DepthPage(stories: List<Story>, articles: Map<String, Article>, viewModel: NewsViewModel) {
    var topic by rememberSaveable { mutableStateOf<DepthTopic?>(null) }
    var info by remember { mutableStateOf<NewsItem?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val actions = rememberArticleActions(viewModel)
    val list = rememberLazyListState()
    val accent = Section.TIEFGANG.accent
    val topics = remember(stories) { stories.associate { it.lead.id to Depth.topic(it.lead.source, it.lead.title, it.lead.teaser) } }
    val shown = stories.filter { topic == null || topics[it.lead.id] == topic }.take(21)
    MarkSeen(list, shown.map { it.lead.id }, viewModel::markSeen)
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "filter") { TopicChips(DepthTopic.entries, topic, { it.title }, accent) { topic = it } }
        if (shown.isEmpty()) item(key = "leer") { Hint("Zu diesem Thema ist gerade nichts da", "Beiträge bleiben hier 14 Tage stehen.") }
        itemsIndexed(shown, key = { _, story -> story.lead.id }) { index, story ->
            PaperCard(Modifier.animateItem()) { StoryView(story, articles, accent, actions, if (index == 0) ArticleSize.LARGE else ArticleSize.LIST, onSourceInfo = { info = it }) }
        }
        item(key = "quelle") { TextButton(onClick = { adding = true }, Modifier.padding(horizontal = 8.dp, vertical = 12.dp)) { Text("Website oder YouTube-Kanal hinzufügen") } }
    }
    info?.let { VoiceDialog(it, viewModel) { info = null } }
    if (adding) AddSourceDialog(viewModel) { adding = false }
}

/** Zeile über der Überschrift, etwa „Analyse · 12 Min. Lesezeit · Maurice Höfgen“. Unbekanntes bleibt weg. */
fun depthMarks(item: NewsItem): List<String> =
    listOfNotNull(item.kind?.label, item.minutes?.let { "$it Min. Lesezeit" }, item.author, if (item.followed) "Du folgst" else null)

/** Haltung der Quelle, dazu Folgen und Stummschalten für Medium und Person. */
@Composable
private fun VoiceDialog(item: NewsItem, viewModel: NewsViewModel, onClose: () -> Unit) {
    val voices by viewModel.voices.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Fertig") } },
        title = { Text(item.source) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Haltung: ${item.lean.label}. Das ist eine grobe Einschätzung.")
                Text("Stimmen, denen du folgst, stehen weiter vorn. Stummgeschaltete verschwinden aus „Tiefgang“.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                for ((name, id) in listOfNotNull(item.source to Voice.ofSource(item.source), item.author?.let { it to Voice.ofAuthor(it) })) {
                    val choice = voices.find { it.id == id }
                    Text(name, Modifier.padding(top = 8.dp), fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((label, muted) in listOf("Folgen" to false, "Stummschalten" to true)) {
                            val on = choice?.muted == muted
                            FilterChip(on, onClick = { viewModel.chooseVoice(id, if (on) null else muted) }, label = { Text(label) }, leadingIcon = if (on) ({ Text("✓") }) else null)
                        }
                    }
                }
            }
        },
    )
}

@Composable
fun CheckChip(label: String, on: Boolean, onClick: () -> Unit) = FilterChip(on, onClick, label = { Text(label) }, leadingIcon = if (on) ({ Text("✓") }) else null)

/** Grobe Einordnung einer Quelle. „Amtlich“ steht nur zur Wahl, wo es schon gilt. */
@Composable
fun LeanChoice(lean: Lean, onChoose: (Lean) -> Unit) {
    Column { for (option in listOf(Lean.LINKS, Lean.MITTE, Lean.KONSERVATIV_LIBERAL, Lean.KEINE) + listOfNotNull(Lean.AMTLICH.takeIf { it == lean })) CheckChip(option.label, lean == option) { onChoose(option) } }
}

@Composable
fun AddSourceDialog(viewModel: NewsViewModel, section: Section = Section.TIEFGANG, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var address by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<FoundFeed?>(null) }
    var lean by remember { mutableStateOf(Lean.KEINE) }
    var target by remember { mutableStateOf(section) }
    fun search() {
        if (searching || address.isBlank()) return
        searching = true
        scope.launch { result = viewModel.findFeed(address); searching = false }
    }
    val found = result as? FoundFeed.Found
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Quelle hinzufügen") },
        dismissButton = { TextButton(onClick = onClose) { Text("Abbrechen") } },
        confirmButton = {
            if (found == null) TextButton(onClick = ::search, enabled = !searching && address.isNotBlank()) { Text("Suchen") }
            else TextButton(onClick = { viewModel.addSource(found.source.copy(lean = lean.id, section = target.id)); onClose() }) { Text("Hinzufügen") }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    address, onValueChange = { address = it; result = null }, Modifier.fillMaxWidth(), label = { Text("Adresse der Website oder des Kanals") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Search), keyboardActions = KeyboardActions { search() },
                )
                if (searching) {
                    Text("Ich suche den Feed …")
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                (result as? FoundFeed.Failed)?.let { Text(it.reason) }
                found?.let {
                    Text("Gefunden: ${it.source.name}", fontWeight = FontWeight.SemiBold)
                    for (title in it.newest) Text("• $title", style = MaterialTheme.typography.bodySmall)
                    Text("In welche Sparte gehört sie?")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (option in Section.entries - Section.HEUTE - Section.VIDEOS) CheckChip(option.title, target == option) { target = option }
                    }
                    if (target == Section.GOOD_NEWS) Text("Auch hier zeigt „Only Good News“ nur, was der Filter für gut befindet.", style = MaterialTheme.typography.bodySmall)
                    Text("Wie ordnest du die Quelle ein?")
                    LeanChoice(lean) { lean = it }
                }
            }
        },
    )
}
