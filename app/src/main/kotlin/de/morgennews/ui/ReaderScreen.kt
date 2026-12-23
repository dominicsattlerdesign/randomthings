package de.morgennews.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.morgennews.R
import de.morgennews.core.ArticleBlock
import de.morgennews.core.BlockKind
import de.morgennews.data.Article
import de.morgennews.data.ReaderState
import de.morgennews.translation.PackState

/** Der ganze Artikel in der App. Der Weg zur Originalseite steht erst am Ende. */
@Composable
fun ReaderScreen(article: Article, state: ReaderState, viewModel: NewsViewModel) {
    BackHandler(onBack = viewModel::closeArticle)
    val actions = rememberArticleActions(viewModel)
    val accent = MaterialTheme.colorScheme.primary
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val shown = state as? ReaderState.Shown
    var original by rememberSaveable(article.id) { mutableStateOf(false) }
    val pack by viewModel.languagePack.collectAsStateWithLifecycle()
    val blocked = shown != null && !shown.complete && pack != PackState.Ready && pack != PackState.Unknown
    val foreign = shown != null && (shown.german != null || shown.untranslatable)
    val blocks = if (shown == null) emptyList() else if (original || shown.german == null) shown.text.blocks else shown.german

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = viewModel::closeArticle) { Icon(painterResource(R.drawable.ic_back), contentDescription = "Zurück") }
                Text(article.sourceName, Modifier.weight(1f).padding(horizontal = 4.dp), maxLines = 1, style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { viewModel.toggleSaved(article) }) {
                    Icon(painterResource(if (article.saved) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark), contentDescription = if (article.saved) "Nicht mehr merken" else "Merken", tint = if (article.saved) accent else quiet)
                }
                TextButton(onClick = { actions.share(article) }) { Text("Teilen") }
            }
            SelectionContainer {
                LazyColumn(Modifier.fillMaxSize(), rememberLazyListState()) {
                    item(key = "kopf") {
                        Column(Modifier.padding(bottom = 8.dp)) {
                            if (LocalPictures.current != PictureAccess.NONE) Picture(article, accent, Modifier.fillMaxWidth().padding(horizontal = 16.dp).aspectRatio(16f / 9), RoundedCornerShape(16.dp))
                            Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (article.isOpinion) Text("Meinung", style = MaterialTheme.typography.labelMedium, color = accent)
                                Text(if (original) article.title else article.shownTitle, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                                val notes = listOfNotNull(
                                    article.sourceName, Formats.moment(article.published), if (!foreign) null else if (original || shown?.untranslatable == true) "Originaltext" else listOfNotNull("Übersetzt", viewModel.translationCredit).joinToString(" · "),
                                )
                                Text(notes.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = quiet)
                                article.imageCredit?.takeIf { article.imageUrl != null }?.let { Text("Bild: $it", style = MaterialTheme.typography.labelSmall, color = quiet) }
                            }
                        }
                    }
                    when (state) {
                        ReaderState.Loading -> item(key = "laden") { Working("Artikel wird geladen …") }
                        is ReaderState.Failed -> item(key = "fehler") {
                            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                article.shownTeaser?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                                Text(state.reason, color = quiet)
                                TextButton(onClick = { viewModel.read(article) }) { Text("Noch einmal versuchen") }
                            }
                        }
                        is ReaderState.Shown -> Unit
                    }
                    itemsIndexed(blocks, key = { i, _ -> "absatz-$i" }) { _, block -> Paragraph(block) }
                    if (shown != null && !shown.complete && !original) item(key = "uebersetzen") {
                        if (blocked) TranslationNotice(viewModel)
                        else Working(if (shown.german.isNullOrEmpty()) "Artikel wird übersetzt …" else "Die Übersetzung geht weiter: ${shown.german.size} von ${shown.text.blocks.size} Absätzen")
                    }
                    if (state is ReaderState.Failed || shown != null && (shown.complete || original || blocked)) item(key = "ende") {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            if (shown?.partial == true) Text("${article.sourceName} zeigt hier nur einen Teil. Der Rest ist auf der Originalseite, vermutlich mit Abo.", style = MaterialTheme.typography.bodyMedium)
                            if (shown?.untranslatable == true) Text("Diese Sprache kann die App nicht übersetzen.", style = MaterialTheme.typography.bodyMedium)
                            if (shown?.german != null) TextButton(onClick = { original = !original }) { Text(if (original) "Übersetzung zeigen" else "Originaltext zeigen") }
                            Button(onClick = { actions.openOriginal(article) }, Modifier.fillMaxWidth()) { Text("Zum Originalartikel") }
                            Text("Öffnet die Seite von ${article.sourceName} im Browser.", style = MaterialTheme.typography.labelSmall, color = quiet)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Paragraph(block: ArticleBlock) {
    val side = Modifier.fillMaxWidth().padding(horizontal = 20.dp)
    when (block.kind) {
        BlockKind.TEXT -> Text(block.text, side.padding(vertical = 7.dp), style = MaterialTheme.typography.bodyLarge)
        BlockKind.HEADING -> Text(block.text, side.padding(top = 18.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        BlockKind.ITEM -> Row(side.padding(vertical = 4.dp)) {
            Text("•", Modifier.padding(end = 10.dp), style = MaterialTheme.typography.bodyLarge)
            Text(block.text, style = MaterialTheme.typography.bodyLarge)
        }
        BlockKind.QUOTE -> Text(block.text, side.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.bodyLarge, fontStyle = FontStyle.Italic)
    }
}

@Composable
private fun Working(text: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}
