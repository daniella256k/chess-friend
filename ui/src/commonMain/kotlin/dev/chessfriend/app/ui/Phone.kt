package dev.chessfriend.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chessfriend.analysis.WinChance
import dev.chessfriend.app.AppController
import dev.chessfriend.app.EngineStatus
import dev.chessfriend.app.EntryKind
import dev.chessfriend.analysis.PositionInsight
import dev.chessfriend.config.PlaySettings
import dev.chessfriend.core.Color
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Phones in portrait, and tablets in portrait (a big board on top suits them
 * better than squeezed columns). The desktop window is at least 900 dp wide,
 * so desktop always gets the wide layout. Phones in landscape get the wide one too.
 */
fun usePhoneLayout(width: Dp, height: Dp): Boolean = width < 600.dp || (width < 900.dp && height > width)

/**
 * The phone layout: the board first, with the coach as a card under it that
 * swipes up into a full sheet (the board shrinks to a thumbnail meanwhile).
 */
@Composable
fun PhoneApp(
    controller: AppController,
    engineShown: Boolean,
    onToggleEngine: () -> Unit,
    onOpenSettings: () -> Unit,
    coachOpenAtStart: Boolean = false,
) {
    var coachOpen by remember { mutableStateOf(coachOpenAtStart) }
    var optionsOpen by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        if (coachOpen) {
            CoachScreen(controller, onClose = { coachOpen = false }, onOpenSettings)
        } else {
            PlayScreen(
                controller, engineShown, onToggleEngine,
                onOpenCoach = { coachOpen = true },
                onOpenOptions = { optionsOpen = true },
                onOpenSettings = onOpenSettings,
            )
        }
        if (optionsOpen) GameOptions(controller, onClose = { optionsOpen = false })
    }
}

@Composable
private fun PlayScreen(
    controller: AppController,
    engineShown: Boolean,
    onToggleEngine: () -> Unit,
    onOpenCoach: () -> Unit,
    onOpenOptions: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val board = controller.board
    val settings = controller.settings
    val topColor = if (controller.flipped) Color.WHITE else Color.BLACK
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The board takes the width, but leaves the coach card, ask field and bars room on short screens.
        val boardSide = minOf(maxWidth - 12.dp, maxHeight - 430.dp).coerceAtLeast(200.dp)
        Column(Modifier.fillMaxSize()) {
            TopBar(controller, onOpenOptions, onOpenSettings)
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (settings.board.showEvalBar) {
                    EvalStrip(controller.currentInsight, controller.flipped, Modifier.width(boardSide).height(14.dp))
                    Spacer(Modifier.height(6.dp))
                }
                CapturedStrip(board.moves, topColor, Modifier.width(boardSide).height(20.dp))
                Spacer(Modifier.height(4.dp))
                ChessBoard(
                    fen = board.fen,
                    flipped = controller.flipped,
                    lastMove = board.lastMove?.let { it.move.from to it.move.to },
                    interactive = controller.humanToMove,
                    showCoordinates = settings.board.showCoordinates,
                    showLegalMoves = settings.board.showLegalMoves,
                    onMove = controller::onUserMove,
                    modifier = Modifier.size(boardSide),
                )
                Spacer(Modifier.height(4.dp))
                CapturedStrip(board.moves, topColor.opposite, Modifier.width(boardSide).height(20.dp))
            }
            Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                MoveStrip(board.moves, controller.moveClasses, controller.currentInsight, board.opening, engineShown, onToggleEngine)
            }
            CoachPeek(controller, onOpenCoach, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp))
            Box(Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp)) {
                QuestionInput(onSend = { controller.ask(it); onOpenCoach() })
            }
            Spacer(Modifier.height(6.dp))
            BottomBar(controller, onOpenCoach)
        }
    }
}

@Composable
private fun TopBar(controller: AppController, onOpenOptions: () -> Unit, onOpenSettings: () -> Unit) {
    val board = controller.board
    val play = controller.settings.play
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp)) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            TurnBadge(turnStateOf(board.status, board.sideToMove, controller.engineThinking, board.lastMove?.san), Modifier.height(32.dp))
            Spacer(Modifier.weight(1f).widthIn(min = 8.dp))
            // The game mode, as on desktop's play buttons: filled against the engine, outlined in free play.
            val label = if (play.vsEngine) "Vs Stockfish · ${play.engineElo}" else "Free play"
            if (play.vsEngine) {
                FilledTonalButton(onOpenOptions, shape = ButtonShape) { Text(label, maxLines = 1, fontSize = 13.sp) }
            } else {
                OutlinedButton(onOpenOptions, shape = ButtonShape) { Text(label, maxLines = 1, fontSize = 13.sp) }
            }
            IconButton(onOpenSettings, Modifier.size(48.dp)) { Icon(AppIcons.Settings, "Settings") }
        }
        (controller.engineStatus as? EngineStatus.Missing)?.let {
            Text(it.message, fontSize = 12.sp, color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The eval bar lying flat: White's share is White's win chance, filled from White's side. */
@Composable
private fun EvalStrip(insight: PositionInsight?, flipped: Boolean, modifier: Modifier) {
    val eval = insight?.eval
    val white = eval?.let { WinChance.of(it.forColor(Color.WHITE)).toFloat() / 100f } ?: 0.5f
    val dark = androidx.compose.ui.graphics.Color(0xFF3A3633)
    val light = androidx.compose.ui.graphics.Color(0xFFF1EDE6)
    Box(modifier.clip(RoundedCornerShape(3.dp)).background(dark)) {
        Box(
            Modifier.fillMaxWidth(white).fillMaxSize()
                .align(if (flipped) Alignment.CenterEnd else Alignment.CenterStart)
                .background(light)
        )
        if (eval != null) {
            val whiteAhead = white >= 0.5f
            val sc = eval.forColor(Color.WHITE)
            val text = when {
                eval.matedBy != null -> "#"
                sc.mate != null -> "M${kotlin.math.abs(sc.mate!!)}"
                else -> "%.1f".format(java.util.Locale.ROOT, kotlin.math.abs(sc.cp!!) / 100.0)
            }
            Text(
                text,
                Modifier.align(if (whiteAhead != flipped) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 6.dp),
                fontSize = 9.sp, fontWeight = FontWeight.Bold, lineHeight = 9.sp,
                color = if (whiteAhead) dark else light,
            )
        }
    }
}

/** The latest coach message, cut to fit; tap or swipe up to open the full chat. */
@Composable
private fun CoachPeek(controller: AppController, onOpen: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    val latest = controller.coachEntries.lastOrNull()
    Column(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onOpen)
            .swipe(onUp = onOpen)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Handle()
        if (latest == null) {
            Text("Make a move and I'll talk you through it.", fontSize = 14.sp)
            controller.configProblem()?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                latest.title, Modifier.weight(1f, fill = false),
                fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            latest.classification?.let { Spacer(Modifier.width(8.dp)); ClassChip(it) }
            if (latest.streaming) {
                Spacer(Modifier.width(8.dp))
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            }
        }
        Spacer(Modifier.height(4.dp))
        val body = latest.error
            ?: latest.text.ifEmpty { if (latest.streaming) (latest.status ?: "Thinking") + "…" else "" }
        Text(
            plainPreview(body), Modifier.weight(1f, fill = false),
            fontSize = 14.sp, lineHeight = 20.sp, overflow = TextOverflow.Ellipsis,
            color = if (latest.error != null) MaterialTheme.colorScheme.error
            else if (latest.kind == EntryKind.QUESTION) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        Text("Tap or swipe up for the full chat", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** Markdown as one plain paragraph, for a preview. */
private fun plainPreview(markdown: String): String =
    markdown.lineSequence()
        .map { it.trim().trimStart('#', '-', '*', '>', ' ').replace("**", "").replace("__", "").replace("`", "") }
        .filter { it.isNotEmpty() }
        .joinToString(" ")

/** The coach open: a board thumbnail with the game state on top, the full coach panel below. */
@Composable
private fun CoachScreen(controller: AppController, onClose: () -> Unit, onOpenSettings: () -> Unit) {
    val board = controller.board
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            // Tap the thumbnail to go back to the full board.
            Box(Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClose)) {
                ChessBoard(
                    fen = board.fen,
                    flipped = controller.flipped,
                    lastMove = board.lastMove?.let { it.move.from to it.move.to },
                    interactive = false,
                    showCoordinates = false,
                    showLegalMoves = false,
                    onMove = { _, _ -> },
                    modifier = Modifier.size(132.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TurnBadge(turnStateOf(board.status, board.sideToMove, controller.engineThinking, board.lastMove?.san), Modifier.height(32.dp))
                val insight = controller.currentInsight
                insight?.lines?.firstOrNull()?.let {
                    Text("${it.eval.display()} · depth ${insight.depth}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                board.lastMove?.let { m ->
                    Text(
                        "Last: ${m.moveNumber}${if (m.color == Color.WHITE) "." else "…"} ${m.san}",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                board.opening?.let {
                    Text(it.opening.name, fontSize = 13.sp, color = MaterialTheme.colorScheme.tertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        CoachPanel(
            controller, onOpenSettings,
            Modifier.weight(1f).fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            onCollapse = onClose,
        )
    }
}

/** The grab handle on top of the coach card and sheet. */
@Composable
internal fun Handle(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(36.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.outline))
    }
}

/** Calls [onUp] or [onDown] after a vertical swipe of at least 40 dp. */
@Composable
internal fun Modifier.swipe(onUp: (() -> Unit)? = null, onDown: (() -> Unit)? = null): Modifier {
    var travel by remember { mutableFloatStateOf(0f) }
    val state = rememberDraggableState { travel += it }
    val threshold = 40f
    return draggable(state, Orientation.Vertical, onDragStopped = {
        if (travel < -threshold) onUp?.invoke()
        if (travel > threshold) onDown?.invoke()
        travel = 0f
    })
}

@Composable
private fun BottomBar(controller: AppController, onOpenCoach: () -> Unit) {
    val hasMoves = controller.board.moves.isNotEmpty()
    var menu by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceAround,
    ) {
        BarItem(AppIcons.Undo, "Undo", hasMoves, controller::undo)
        BarItem(AppIcons.Review, "Review", hasMoves && !controller.coachBusy) { controller.reviewLastMove(); onOpenCoach() }
        BarItem(AppIcons.Swap, "Swap side", true, controller::swapSide)
        BarItem(AppIcons.New, "New game", true, controller::newGame)
        Box {
            BarItem(AppIcons.More, "More", true) { menu = true }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Copy PGN") }, enabled = hasMoves,
                    onClick = { menu = false; scope.launch { clipboard.setClipEntry(plainTextClip(controller.pgn())) } },
                )
                DropdownMenuItem(
                    text = { Text("Assess position") }, enabled = !controller.coachBusy,
                    onClick = { menu = false; controller.reviewPosition(); onOpenCoach() },
                )
                DropdownMenuItem(
                    text = { Text("Clear chat") }, enabled = controller.coachEntries.isNotEmpty(),
                    onClick = { menu = false; controller.clearChat() },
                )
            }
        }
    }
}

@Composable
private fun BarItem(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.widthIn(min = 64.dp).heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** Opponent and side, as a panel from the bottom: the phone's version of desktop's play buttons and Elo field. */
@Composable
private fun GameOptions(controller: AppController, onClose: () -> Unit) {
    Scrim(onClose) {
        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            val play = controller.settings.play
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Handle(Modifier.swipe(onDown = onClose))
                Text("Game", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Play against Stockfish", Modifier.weight(1f), fontSize = 16.sp)
                    Switch(play.vsEngine, onCheckedChange = { on ->
                        val s = controller.settings
                        controller.saveSettings(s.copy(play = s.play.copy(vsEngine = on)))
                    })
                }
                // Moves in steps of 10 while dragging; saved when the drag ends.
                var elo by remember { mutableFloatStateOf(play.engineElo.toFloat()) }
                LaunchedEffect(play.engineElo) { elo = play.engineElo.toFloat() }
                val range = PlaySettings.ELO_RANGE
                Text(
                    "Opponent strength: ${(elo / 10).roundToInt() * 10} Elo",
                    fontSize = 16.sp,
                    color = if (play.vsEngine) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = elo,
                    onValueChange = { elo = it },
                    onValueChangeFinished = {
                        val s = controller.settings
                        val v = ((elo / 10).roundToInt() * 10).coerceIn(range)
                        controller.saveSettings(s.copy(play = s.play.copy(engineElo = v)))
                    },
                    valueRange = range.first.toFloat()..range.last.toFloat(),
                    enabled = play.vsEngine,
                )
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("You play ${if (play.playerColor == Color.WHITE) "White" else "Black"}", Modifier.weight(1f), fontSize = 16.sp)
                    OutlinedButton(controller::swapSide, shape = ButtonShape) { Text("Swap side") }
                }
                Button(onClose, Modifier.align(Alignment.End).heightIn(min = 48.dp), shape = ButtonShape) { Text("Done") }
            }
        }
    }
}

/** A dimmed backdrop that closes on a tap outside its content. */
@Composable
internal fun Scrim(onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        content = content,
    )
}
