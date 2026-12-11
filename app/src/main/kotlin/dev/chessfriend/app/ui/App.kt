package dev.chessfriend.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import dev.chessfriend.app.AppController
import dev.chessfriend.app.EngineStatus
import dev.chessfriend.core.Color
import dev.chessfriend.core.GameStatus

@Composable
fun App(controller: AppController) {
    var settingsOpen by remember { mutableStateOf(false) }
    // Engine lines start hidden so the top move isn't always in view; one toggle for both layouts.
    var engineShown by remember { mutableStateOf(false) }
    val toggleEngine = { engineShown = !engineShown }
    ChessFriendTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            // Widths are worked out here, not left to weights, so nothing gets squeezed off screen:
            // the coach keeps a usable width, the moves column drops out first, the board takes the rest.
            BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
                val gap = 16.dp
                val showSide = maxWidth >= 1150.dp
                val sideWidth = 210.dp
                val coachWidth = (maxWidth * 0.38f).coerceIn(340.dp, 600.dp)
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    BoardColumn(controller, compact = !showSide, engineShown, toggleEngine, modifier = Modifier.weight(1f).fillMaxHeight())
                    if (showSide) SideColumn(controller, engineShown, toggleEngine, Modifier.width(sideWidth).fillMaxHeight())
                    CoachPanel(controller, onOpenSettings = { settingsOpen = true }, modifier = Modifier.width(coachWidth).fillMaxHeight())
                }
            }
        }
        if (settingsOpen) SettingsWindow(controller, onClose = { settingsOpen = false })
        controller.pendingPromotion?.let { PromotionDialog(controller.board.sideToMove, controller::choosePromotion) }
    }
}

@Composable
private fun BoardColumn(controller: AppController, compact: Boolean, engineShown: Boolean, onToggleEngine: () -> Unit, modifier: Modifier) {
    val board = controller.board
    val settings = controller.settings
    Column(modifier) {
        // Takes all spare height (the board stays at its top), so the controls sit at the bottom of the window.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val barSpace = if (settings.board.showEvalBar) 30.dp else 0.dp
            val statusHeight = 28.dp
            val statusGap = 8.dp
            // A strip of captured pieces above and below the board, for the player on that side.
            val capturedHeight = 22.dp
            val capturedGap = 4.dp
            val capturedSpace = (capturedHeight + capturedGap) * 2
            val side = minOf(maxWidth - barSpace, maxHeight - statusHeight - statusGap - capturedSpace).coerceAtLeast(0.dp)
            val topColor = if (controller.flipped) Color.WHITE else Color.BLACK
            Column(Modifier.width(side + barSpace)) {
                // As wide as the board, so the engine name lines up with the board's right edge.
                StatusLine(controller, Modifier.fillMaxWidth().height(statusHeight))
                Spacer(Modifier.height(statusGap))
                CapturedStrip(board.moves, topColor, Modifier.padding(start = barSpace).fillMaxWidth().height(capturedHeight))
                Spacer(Modifier.height(capturedGap))
                Row(Modifier.height(side)) {
                    if (settings.board.showEvalBar) {
                        EvalBar(controller.currentInsight, controller.flipped, Modifier.padding(end = 8.dp))
                    }
                    ChessBoard(
                        fen = board.fen,
                        flipped = controller.flipped,
                        lastMove = board.lastMove?.let { it.move.from to it.move.to },
                        interactive = controller.humanToMove,
                        showCoordinates = settings.board.showCoordinates,
                        showLegalMoves = settings.board.showLegalMoves,
                        onMove = controller::onUserMove,
                        modifier = Modifier.size(side),
                    )
                }
                Spacer(Modifier.height(capturedGap))
                CapturedStrip(board.moves, topColor.opposite, Modifier.padding(start = barSpace).fillMaxWidth().height(capturedHeight))
            }
        }
        if (compact) {
            // No room for the moves column: a one-line strip under the board instead.
            Spacer(Modifier.height(8.dp))
            MoveStrip(controller.board.moves, controller.moveClasses, controller.currentInsight, controller.board.opening, engineShown, onToggleEngine)
        }
        Spacer(Modifier.height(12.dp))
        GameControls(controller)
    }
}

@Composable
private fun StatusLine(controller: AppController, modifier: Modifier) {
    val board = controller.board
    val text = when (val s = board.status) {
        GameStatus.Ongoing -> when {
            controller.engineThinking -> "Stockfish is thinking"
            else -> "${board.sideToMove.displayName} to move"
        }
        else -> s.describe().replaceFirstChar { it.uppercase() }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        val (engineText, isError) = when (val e = controller.engineStatus) {
            EngineStatus.Starting -> "Starting engine" to false
            is EngineStatus.Ready -> e.name to false
            is EngineStatus.Missing -> e.message to true
        }
        Text(
            engineText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp).weight(1f),
        )
    }
}

@Composable
private fun GameControls(controller: AppController) {
    val play = controller.settings.play
    val hasMoves = controller.board.moves.isNotEmpty()
    ShrinkRow(Modifier.fillMaxWidth()) {
        RowButton("New Game", controller::newGame)
        RowButton("Undo", controller::undo, enabled = hasMoves)
        RowButton("Flip", controller::flip)
        RowButton("Copy PGN", controller::copyPgn, enabled = hasMoves)
        // Play-mode toggles: filled when on, outlined when off.
        RowButton(
            if (play.vsEngine) "Vs Stockfish ${play.engineElo}" else "Free Play",
            { controller.saveSettings(controller.settings.copy(play = play.copy(vsEngine = !play.vsEngine))) },
            style = if (play.vsEngine) RowButtonStyle.Tonal else RowButtonStyle.Outlined,
        )
        if (play.vsEngine) {
            RowButton(
                "I Play ${if (play.playerColor == Color.WHITE) "White" else "Black"}",
                {
                    controller.saveSettings(controller.settings.copy(play = play.copy(playerColor = play.playerColor.opposite)))
                    controller.newGame()
                },
                style = RowButtonStyle.Tonal,
            )
        }
    }
}

@Composable
private fun SideColumn(controller: AppController, engineShown: Boolean, onToggleEngine: () -> Unit, modifier: Modifier) {
    Column(modifier) {
        OpeningLabel(controller.board.opening, Modifier.fillMaxWidth().padding(bottom = 8.dp))
        SectionTitle("Moves")
        MoveList(controller.board.moves, controller.moveClasses, Modifier.weight(1f).fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        SectionTitle("Engine", expanded = engineShown, onToggle = onToggleEngine)
        if (engineShown) EngineLines(controller.currentInsight, Modifier.fillMaxWidth())
    }
}
