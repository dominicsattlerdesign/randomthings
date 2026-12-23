package de.morgennews.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.morgennews.core.GameState
import de.morgennews.core.NbaBoard
import de.morgennews.core.NbaGame
import de.morgennews.core.NbaRow
import de.morgennews.core.Section

/** Ergebnisse des letzten Spieltags und die Tabelle, oben in der Sparte NBA. */
@Composable
fun NbaCard(board: NbaBoard) {
    val accent = Section.NBA.accent
    val hide = LocalHideResults.current
    var table by rememberSaveable { mutableStateOf(false) }
    var east by rememberSaveable { mutableStateOf(false) }
    var revealed by rememberSaveable(hide) { mutableStateOf(false) }
    val covered = hide && !revealed
    val games = board.latestDay
    PaperCard {
        Column(Modifier.padding(vertical = 12.dp)) {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!table, onClick = { table = false }, label = { Text("Spiele") })
                FilterChip(table, onClick = { table = true }, label = { Text("Tabelle") })
            }
            if (covered) {
                Text(if (table) "Die Tabelle ist verdeckt, weil sie Ergebnisse verrät." else "Ergebnisse sind verdeckt.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextLink("Ergebnisse zeigen", accent, Modifier.padding(horizontal = 12.dp)) { revealed = true }
            }
            if (table) {
                if (covered) return@Column
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!east, onClick = { east = false }, label = { Text("Westen") })
                    FilterChip(east, onClick = { east = true }, label = { Text("Osten") })
                }
                Standings(if (east) board.east else board.west)
            } else {
                games.firstOrNull()?.let {
                    val title = Formats.gameDay(games.maxOf { g -> g.start }).replaceFirstChar(Char::uppercase)
                    Text(title, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = accent)
                } ?: Text("Gerade gibt es keine Ergebnisse.", Modifier.padding(16.dp))
                games.forEachIndexed { i, game ->
                    if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Game(game, covered)
                }
                if (games.isNotEmpty()) Text("Links die Heimmannschaft · Quelle: ESPN", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Game(game: NbaGame, covered: Boolean) {
    val winner = game.winner.takeUnless { covered }
    val points = if (game.state == GameState.UPCOMING) "${Formats.clock(game.start)} Uhr" else if (covered) "– : –" else "${game.homePoints ?: "–"} : ${game.awayPoints ?: "–"}"
    val note = when { game.state == GameState.LIVE -> "läuft"; game.overtime && !covered -> "n. V."; else -> null }
    Row(
        Modifier.fillMaxWidth().then(if (game.has(NbaBoard.LAKERS)) Modifier.background(LakersGold.copy(alpha = 0.16f)) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = "${game.home} gegen ${game.away}, $points${note?.let { ", $it" }.orEmpty()}" }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(game.home, Modifier.weight(1f), fontWeight = if (winner == game.home) FontWeight.Bold else FontWeight.Normal)
        Column(Modifier.padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(points, fontWeight = FontWeight.SemiBold)
            note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text(game.away, Modifier.weight(1f), textAlign = TextAlign.End, fontWeight = if (winner == game.away) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
private fun Standings(rows: List<NbaRow>) {
    if (rows.isEmpty()) return Text("Die Tabelle ist noch nicht geladen.", Modifier.padding(16.dp))
    // Die Spalten wachsen mit der Schriftgröße, damit nichts abgeschnitten wird.
    val scale = LocalDensity.current.fontScale
    @Composable fun Line(cells: List<String>, modifier: Modifier = Modifier, bold: Boolean = false, quiet: Boolean = false) {
        val style = if (quiet) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodyMedium
        Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            cells.forEachIndexed { i, cell ->
                Text(
                    cell, if (i == 1) Modifier.weight(1f) else Modifier.width(listOf(26, 0, 32, 32, 48, 44)[i].dp * scale), style = style, textAlign = if (i < 2) TextAlign.Start else TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (bold) FontWeight.Bold else null, color = if (quiet) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
    Line(listOf("", "Team", "S", "N", "Rückst.", "Serie"), quiet = true)
    for (row in rows) {
        // Bis Platz 6 direkt in den Play-offs, bis Platz 10 im Play-in-Turnier.
        if (row.rank == 7 || row.rank == 11) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Section.NBA.accent.copy(alpha = 0.5f))
        val lakers = row.team == NbaBoard.LAKERS
        Line(listOf("${row.rank}", row.team, "${row.wins}", "${row.losses}", row.behind, row.streak), if (lakers) Modifier.background(LakersGold.copy(alpha = 0.16f)) else Modifier, bold = lakers)
    }
    Text("Platz 1 bis 6: Play-offs, 7 bis 10: Play-in · S = Siege, N = Niederlagen · Quelle: ESPN", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
