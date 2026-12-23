package de.morgennews.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.morgennews.Pictures
import de.morgennews.R
import de.morgennews.data.PictureMode

private enum class Area(val label: String, val icon: Int) {
    NEWS("Nachrichten", R.drawable.ic_news),
    SAVED("Gemerkt", R.drawable.ic_bookmark),
    SETTINGS("Einstellungen", R.drawable.ic_settings),
}

@Composable
fun MorgenNewsRoot(viewModel: NewsViewModel) {
    val welcomed by viewModel.welcomed.collectAsStateWithLifecycle()
    val look = viewModel.look.collectAsStateWithLifecycle().value ?: return
    MorgenNewsTheme(look.font.scale) { CompositionLocalProvider(LocalPictures provides pictureAccess(look.pictures)) { Areas(viewModel, welcomed) } }
}

/** Bei „Nur im WLAN“ zeigt die App über Mobilfunk noch die Bilder, die schon auf dem Gerät liegen. */
@Composable
private fun pictureAccess(mode: PictureMode): PictureAccess = when (mode) {
    PictureMode.ALWAYS -> PictureAccess.LOAD
    PictureMode.NEVER -> PictureAccess.NONE
    PictureMode.WIFI -> {
        val context = LocalContext.current
        val metered by remember(context) { Pictures.metered(context) }.collectAsStateWithLifecycle(true)
        if (metered) PictureAccess.STORED else PictureAccess.LOAD
    }
}

/** Zeigt Bestätigungen und bietet an, sie zurückzunehmen. */
@Composable
private fun NoticeHost(viewModel: NewsViewModel) {
    val host = remember { SnackbarHostState() }
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    LaunchedEffect(notice) {
        val current = notice ?: return@LaunchedEffect
        val answer = host.showSnackbar(current.text, actionLabel = "Rückgängig", duration = SnackbarDuration.Long)
        viewModel.noticeShown(current, takeBack = answer == SnackbarResult.ActionPerformed)
    }
    SnackbarHost(host)
}

@Composable
private fun Areas(viewModel: NewsViewModel, welcomed: Boolean?) {
    if (welcomed == false) return MorningSetup(onDone = viewModel::setWelcomed)
    var area by rememberSaveable { mutableStateOf(Area.NEWS) }
    BackHandler(enabled = area != Area.NEWS) { area = Area.NEWS }
    val requested by viewModel.requested.collectAsStateWithLifecycle()
    LaunchedEffect(requested) { if (requested != null) area = Area.NEWS }
    val holder = rememberSaveableStateHolder()
    val article by viewModel.openArticle.collectAsStateWithLifecycle()
    val link by viewModel.requestedArticle.collectAsStateWithLifecycle()
    val actions = rememberArticleActions(viewModel)
    LaunchedEffect(link) { link?.let { actions.open(it); viewModel.linkOpened() } }
    // Die Seite darunter bleibt bestehen, damit man nach dem Lesen an derselben Stelle weitermacht. Vorgelesen wird sie solange nicht.
    Box(Modifier.fillMaxSize()) {
        Pages(viewModel, area, holder, onArea = { area = it }, if (article == null) Modifier else Modifier.clearAndSetSemantics {})
        article?.let {
            val state by viewModel.reading.collectAsStateWithLifecycle()
            ReaderScreen(it, state, viewModel)
        }
        if (article != null) Box(Modifier.align(Alignment.BottomCenter).safeDrawingPadding()) { NoticeHost(viewModel) }
    }
}

@Composable
private fun Pages(viewModel: NewsViewModel, area: Area, holder: SaveableStateHolder, onArea: (Area) -> Unit, modifier: Modifier) {
    val reading by viewModel.openArticle.collectAsStateWithLifecycle()
    Scaffold(
        modifier,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { if (reading == null) NoticeHost(viewModel) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                for (entry in Area.entries) NavigationBarItem(
                    selected = area == entry,
                    onClick = { onArea(entry) },
                    icon = { Icon(painterResource(entry.icon), contentDescription = null) },
                    label = { Text(entry.label) },
                )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            Crossfade(area, label = "Bereich") { shown -> holder.SaveableStateProvider(shown.name) { Column {
                when (shown) {
                    Area.NEWS -> NewsScreen(viewModel)
                    Area.SAVED -> {
                        val saved by viewModel.saved.collectAsStateWithLifecycle()
                        ScreenTitle("Gemerkt")
                        val covers by viewModel.savedCovers.collectAsStateWithLifecycle()
                        if (saved.isEmpty()) Hint("Noch nichts gemerkt", "Tippe bei einer Meldung auf das Lesezeichen. Dann bleibt sie hier, bis du sie wieder entfernst.")
                        else covers?.let { ArticleList(saved, it, accent = MaterialTheme.colorScheme.primary, rememberArticleActions(viewModel)) }
                    }
                    Area.SETTINGS -> SettingsScreen(viewModel)
                }
            } } }
        }
    }
}
