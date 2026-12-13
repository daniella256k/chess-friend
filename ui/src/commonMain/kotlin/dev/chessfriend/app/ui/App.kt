package dev.chessfriend.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboard
import kotlinx.coroutines.launch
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
import dev.chessfriend.config.Opponent
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned

@Composable
fun App(
    controller: AppController,
    /** Phone layout only: start with the coach sheet open (for snapshots). */
    phoneCoachOpen: Boolean = false,
) {
    var settingsOpen by remember { mutableStateOf(false) }
    var pasteOpen by remember { mutableStateOf(false) }
    // Engine lines start hidden so the top move isn't always in view; one toggle for both layouts.
    var engineShown by remember { mutableStateOf(false) }
    val toggleEngine = { engineShown = !engineShown }
    // Compose keeps a field focused when you click elsewhere; for the inline Elo field,
    // a press anywhere outside it ends the edit (which saves what was typed).
    val editingBounds = remember { mutableStateOf<Rect?>(null) }
    val focusManager = LocalFocusManager.current
    var surfaceCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    ChessFriendTheme {
        CompositionLocalProvider(LocalEditingBounds provides editingBounds) { Surface(
            Modifier.fillMaxSize()
                .onGloballyPositioned { surfaceCoords = it }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val bounds = editingBounds.value ?: return@awaitEachGesture
                        val atRoot = surfaceCoords?.localToRoot(down.position) ?: down.position
                        if (!bounds.contains(atRoot)) focusManager.clearFocus()
                    }
                },
            color = MaterialTheme.colorScheme.background,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                if (usePhoneLayout(maxWidth, maxHeight)) {
                    // Phones: settings and promotion stay inside the app instead of opening windows.
                    PhoneApp(controller, engineShown, toggleEngine, onOpenSettings = { settingsOpen = true }, onPastePgn = { pasteOpen = true }, coachOpenAtStart = phoneCoachOpen)
                    if (settingsOpen) SettingsPage(controller, onClose = { settingsOpen = false })
                    PlatformBackHandler(enabled = settingsOpen) { settingsOpen = false }
                    if (pasteOpen) PastePgnOverlay(controller, onClose = { pasteOpen = false })
                    controller.pendingPromotion?.let { PromotionOverlay(controller.board.sideToMove, controller::choosePromotion) }
                } else {
                    WideLayout(controller, engineShown, toggleEngine, onOpenSettings = { settingsOpen = true }, onPastePgn = { pasteOpen = true })
                    if (pasteOpen) PastePgnDialog(controller, onClose = { pasteOpen = false })
                    if (settingsOpen) SettingsWindow(controller, onClose = { settingsOpen = false })
                    controller.pendingPromotion?.let { PromotionDialog(controller.board.sideToMove, controller::choosePromotion) }
                }
            }
        } }
    }
}

/** Desktop and tablets: board, moves (when there's room) and coach side by side. */
@Composable
private fun WideLayout(controller: AppController, engineShown: Boolean, toggleEngine: () -> Unit, onOpenSettings: () -> Unit, onPastePgn: () -> Unit) {
    // Widths are worked out here, not left to weights, so nothing gets squeezed off screen:
    // the coach keeps a usable width, the moves column drops out first, the board takes the rest.
    BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
        val gap = 16.dp
        val showSide = maxWidth >= 1150.dp
        val sideWidth = 210.dp
        val coachWidth = (maxWidth * 0.38f).coerceIn(340.dp, 600.dp)
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            // A press here ends typing in the coach's question field, so the arrow keys step through the moves again.
            BoardColumn(controller, compact = !showSide, engineShown, toggleEngine, onPastePgn, modifier = Modifier.weight(1f).fillMaxHeight().clearFocusOnPress())
            if (showSide) SideColumn(controller, engineShown, toggleEngine, Modifier.width(sideWidth).fillMaxHeight().clearFocusOnPress())
            CoachPanel(controller, onOpenSettings = onOpenSettings, modifier = Modifier.width(coachWidth).fillMaxHeight())
        }
    }
}

/**
 * The left and right arrow keys step through the moves. For the window's
 * unhandled keys: a text field being typed in keeps its arrows to itself.
 */
fun AppController.onStepKey(e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown || e.isCtrlPressed || e.isAltPressed || e.isShiftPressed || e.isMetaPressed) return false
    when (e.key) {
        Key.DirectionLeft -> stepBack()
        Key.DirectionRight -> stepForward()
        else -> return false
    }
    return true
}

/** Where the field being edited sits (in root coordinates), or null when nothing is being edited. */
private val LocalEditingBounds = staticCompositionLocalOf<MutableState<Rect?>> { mutableStateOf(null) }

/** Takes the focus from any text field on a press, except one on the Elo field being edited. */
@Composable
private fun Modifier.clearFocusOnPress(): Modifier {
    val focusManager = LocalFocusManager.current
    val editing = LocalEditingBounds.current
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (editing.value == null) focusManager.clearFocus()
        }
    }
}

@Composable
private fun BoardColumn(controller: AppController, compact: Boolean, engineShown: Boolean, onToggleEngine: () -> Unit, onPastePgn: () -> Unit, modifier: Modifier) {
    val board = controller.shown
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
            MoveStrip(controller, engineShown, onToggleEngine)
        }
        Spacer(Modifier.height(12.dp))
        GameControls(controller, onPastePgn)
    }
}

@Composable
private fun StatusLine(controller: AppController, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        TurnBadge(turnStateOf(controller))
        val problem = controller.engineProblem
        val isError = problem != null
        val engineText = problem ?: (controller.engineStatus as? EngineStatus.Ready)?.name ?: "Starting engine"
        Text(
            engineText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp).weight(1f),
        )
    }
}

@Composable
private fun GameControls(controller: AppController, onPastePgn: () -> Unit) {
    val play = controller.settings.play
    val hasMoves = controller.board.moves.isNotEmpty()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    ShrinkRow(Modifier.fillMaxWidth()) {
        RowButton("Undo", controller::undo, enabled = controller.canUndo)
        Box {
            var menu by remember { mutableStateOf(false) }
            RowButton("PGN \u25BE", { menu = true })
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Copy PGN") }, enabled = hasMoves,
                    onClick = { menu = false; scope.launch { clipboard.setClipEntry(plainTextClip(controller.pgn())) } },
                )
                DropdownMenuItem(text = { Text("Paste PGN") }, onClick = { menu = false; onPastePgn() })
            }
        }
        // Who plays the other side: filled against the computer, outlined in free play.
        Box {
            var menu by remember { mutableStateOf(false) }
            RowButton(
                if (play.vsEngine) "Vs ${play.opponent.displayName}" else "${play.opponent.displayName} \u25BE",
                { menu = true },
                style = if (play.vsEngine) RowButtonStyle.Tonal else RowButtonStyle.Outlined,
                trailing = if (!play.vsEngine) null else { font ->
                    EloField(play.elo, play.opponent.eloRange, font) { elo ->
                        val s = controller.settings
                        controller.saveSettings(s.copy(play = s.play.withElo(elo)))
                    }
                    Text(" \u25BE", fontSize = font, maxLines = 1)
                },
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                for (opponent in Opponent.entries) DropdownMenuItem(
                    text = { Text(opponent.displayName, fontWeight = if (opponent == play.opponent) FontWeight.Bold else null) },
                    onClick = {
                        menu = false
                        // Read settings fresh: opening the menu may have saved an Elo edit.
                        val s = controller.settings
                        controller.saveSettings(s.copy(play = s.play.copy(opponent = opponent)))
                    },
                )
            }
        }
        // Swaps sides mid-game and turns the board; New Game keeps the chosen colour.
        RowButton(
            "Playing ${if (play.playerColor == Color.WHITE) "White" else "Black"} ⇄",
            controller::swapSide,
            style = RowButtonStyle.Tonal,
        )
        RowButton("New Game", controller::newGame)
    }
}

/**
 * The opponent's Elo, typed straight into the pill. Digits only, up to four; the
 * field grows with what's typed. Enter or clicking away saves it, clamped to
 * [range]; an empty field or Escape puts back the current setting.
 */
@Composable
private fun EloField(elo: Int, range: IntRange, fontSize: TextUnit, onCommit: (Int) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(elo.toString())) }
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val editingBounds = LocalEditingBounds.current
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // Whenever it isn't being edited, the field shows the saved setting.
    LaunchedEffect(elo, focused) { if (!focused) value = TextFieldValue(elo.toString()) }

    val color = LocalContentColor.current
    val style = LocalTextStyle.current.merge(TextStyle(fontSize = fontSize, color = color))
    val measurer = rememberTextMeasurer()
    val width = with(LocalDensity.current) { measurer.measure(value.text.ifEmpty { "0" }, style).size.width.toDp() } + 2.dp

    BasicTextField(
        value = value,
        onValueChange = { v ->
            val digits = v.text.filter(Char::isDigit).take(4)
            value = if (digits == v.text) v else v.copy(text = digits, selection = TextRange(digits.length))
        },
        singleLine = true,
        textStyle = style,
        cursorBrush = SolidColor(color),
        modifier = Modifier
            .padding(start = 5.dp)
            .width(width)
            .onGloballyPositioned { c ->
                coords = c
                if (focused) editingBounds.value = c.boundsInRoot()
            }
            .onFocusChanged { state ->
                if (state.isFocused && !focused) {
                    // Select it all, so typing replaces the number.
                    value = value.copy(selection = TextRange(0, value.text.length))
                    editingBounds.value = coords?.boundsInRoot()
                } else if (!state.isFocused && focused) {
                    editingBounds.value = null
                    // Whatever was typed counts; an empty field keeps the current setting.
                    value.text.toIntOrNull()?.let { onCommit(it.coerceIn(range)) }
                }
                focused = state.isFocused
            }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.Enter, Key.NumPadEnter -> { focusManager.clearFocus(); true }
                    Key.Escape -> { value = TextFieldValue(elo.toString()); focusManager.clearFocus(); true }
                    else -> false
                }
            }
            // A thin underline marks it as editable; full strength while typing.
            .drawBehind {
                val y = size.height + 1.dp.toPx()
                drawLine(color.copy(alpha = if (focused) 0.9f else 0.35f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            },
    )
}

@Composable
private fun SideColumn(controller: AppController, engineShown: Boolean, onToggleEngine: () -> Unit, modifier: Modifier) {
    Column(modifier) {
        OpeningLabel(controller.shown.opening, Modifier.fillMaxWidth().padding(bottom = 8.dp))
        SectionTitle("Moves")
        MoveList(controller.board.moves, controller.moveClasses, controller.shown.moves.size, controller::view, Modifier.weight(1f).fillMaxWidth())
        StepArrows(controller.canStepBack, controller.canStepForward, controller::stepBack, controller::stepForward, Modifier.fillMaxWidth().padding(vertical = 6.dp))
        SectionTitle("Engine", expanded = engineShown, onToggle = onToggleEngine)
        if (engineShown) EngineLines(controller.currentInsight, Modifier.fillMaxWidth())
    }
}
