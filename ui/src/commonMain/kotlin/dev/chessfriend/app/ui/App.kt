package dev.chessfriend.app.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import dev.chessfriend.app.AppController
import dev.chessfriend.app.EngineStatus
import dev.chessfriend.core.Color
import dev.chessfriend.core.GameStatus
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
    val coaches = remember(controller) { CoachManager(controller) }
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
                    PhoneApp(controller, engineShown, toggleEngine, onOpenSettings = { settingsOpen = true }, onPastePgn = { pasteOpen = true }, onManageCoaches = coaches::open, coachOpenAtStart = phoneCoachOpen)
                    if (settingsOpen) SettingsPage(controller, onClose = { settingsOpen = false }, onManageCoaches = coaches::open)
                    PlatformBackHandler(enabled = settingsOpen) { settingsOpen = false }
                    if (coaches.isOpen) CoachManagerPage(controller, coaches)
                    if (pasteOpen) PastePgnOverlay(controller, onClose = { pasteOpen = false })
                    controller.pendingPromotion?.let { PromotionOverlay(controller.board.sideToMove, controller::choosePromotion) }
                } else {
                    WideLayout(controller, engineShown, toggleEngine, onOpenSettings = { settingsOpen = true }, onPastePgn = { pasteOpen = true }, onManageCoaches = coaches::open)
                    if (pasteOpen) PastePgnDialog(controller, onClose = { pasteOpen = false })
                    if (settingsOpen) SettingsWindow(controller, coaches, onClose = { settingsOpen = false })
                    else if (coaches.isOpen) CoachManagerWindow(controller, coaches)
                    controller.pendingPromotion?.let { PromotionDialog(controller.board.sideToMove, controller::choosePromotion) }
                }
            }
        } }
    }
}

/** Desktop and tablets: board, moves (when there's room) and coach side by side. */
@Composable
private fun WideLayout(controller: AppController, engineShown: Boolean, toggleEngine: () -> Unit, onOpenSettings: () -> Unit, onPastePgn: () -> Unit, onManageCoaches: () -> Unit) {
    // Widths are worked out here, not left to weights, so nothing gets squeezed off screen:
    // the coach keeps a usable width, the moves column drops out first, the board takes the rest.
    BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
        val gap = 16.dp
        val showSide = maxWidth >= 1150.dp
        val short = maxHeight < 500.dp
        val sideWidth = 210.dp
        val coachWidth = (maxWidth * 0.38f).coerceIn(340.dp, 600.dp)
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            // A press here ends typing in the coach's question field, so the arrow keys step through the moves again.
            BoardColumn(controller, compact = !showSide, short = short, engineShown, toggleEngine, onPastePgn, modifier = Modifier.weight(1f).fillMaxHeight().clearFocusOnPress())
            if (showSide) SideColumn(controller, engineShown, toggleEngine, Modifier.width(sideWidth).fillMaxHeight().clearFocusOnPress())
            val panel = Modifier.width(coachWidth).fillMaxHeight()
            if (controller.openReview != null) ReviewPanel(controller, panel)
            else CoachPanel(controller, onOpenSettings = onOpenSettings, onManageCoaches = onManageCoaches, modifier = panel)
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
private fun BoardColumn(controller: AppController, compact: Boolean, short: Boolean, engineShown: Boolean, onToggleEngine: () -> Unit, onPastePgn: () -> Unit, modifier: Modifier) {
    val board = controller.shown
    val settings = controller.settings
    // In a low window, such as a phone on its side, a review gives the board the room of the move strip: its graph steps too.
    val lowReview = short && controller.openReview != null
    Column(modifier) {
        // Takes all spare height (the board stays at its top), so the controls sit at the bottom of the window.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val barSpace = if (settings.board.showEvalBar) 30.dp else 0.dp
            val statusHeight = 28.dp
            val statusGap = 8.dp
            // Above and below the board, with the pieces captured by the player on that side.
            val rim = 26.dp
            val side = minOf(maxWidth - barSpace, maxHeight - statusHeight - statusGap - rim * 2).coerceAtLeast(0.dp)
            val topColor = if (controller.flipped) Color.WHITE else Color.BLACK
            Column(Modifier.width(if (lowReview) maxWidth else side + barSpace)) {
                // As wide as the board, so the engine name lines up with the board's right edge.
                StatusLine(controller, Modifier.fillMaxWidth().height(statusHeight))
                Spacer(Modifier.height(statusGap))
                Row(Modifier.height(side + rim * 2)) {
                    if (settings.board.showEvalBar) {
                        // Beside the board itself, not its rim.
                        EvalBar(controller.currentInsight, controller.flipped, Modifier.padding(top = rim, bottom = rim, end = 8.dp))
                    }
                    RimmedBoard(board.moves, topColor, rim, Modifier.width(side)) {
                        ChessBoard(
                            fen = board.fen,
                            flipped = controller.flipped,
                            lastMove = board.lastMove?.let { it.move.from to it.move.to },
                            interactive = controller.humanToMove,
                            showCoordinates = settings.board.showCoordinates,
                            showLegalMoves = settings.board.showLegalMoves,
                            onMove = controller::onUserMove,
                            modifier = Modifier.size(side),
                            arrows = controller.boardArrows,
                        )
                    }
                }
            }
        }
        if (compact && !lowReview) {
            // No room for the moves column: a one-line strip under the board instead.
            Spacer(Modifier.height(8.dp))
            MoveStrip(controller, engineShown, onToggleEngine)
        }
        Spacer(Modifier.height(12.dp))
        if (controller.openReview != null) ReviewBar(controller, oneRow = short) else GameBar(controller, onPastePgn)
    }
}

@Composable
private fun StatusLine(controller: AppController, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        TurnBadge(turnStateOf(controller))
        ArrowLegend(controller.boardArrows, Modifier.padding(start = 12.dp))
        val problem = controller.engineProblem
        val isError = problem != null
        val engineText = problem ?: (controller.engineStatus as? EngineStatus.Ready)?.name ?: "Starting engine"
        Text(
            engineText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp).weight(1f),
        )
        if (controller.canRestartEngine) RestartEngineButton(controller, Modifier.fillMaxHeight())
    }
}

/** Shown next to the error after an engine crashed or stopped responding. */
@Composable
internal fun RestartEngineButton(controller: AppController, modifier: Modifier = Modifier) {
    Box(
        modifier.padding(start = 8.dp).clip(RoundedCornerShape(6.dp))
            .clickable(role = Role.Button, onClick = controller::restartEngine).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("Restart Engine", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false)
    }
}

/**
 * The opponent's Elo, typed straight into the game bar. Digits only, up to four; the
 * field grows with what's typed. Enter or clicking away saves it, clamped to
 * [range]; an empty field or Escape puts back the current setting.
 */
@Composable
internal fun EloField(elo: Int, range: IntRange, fontSize: TextUnit, onCommit: (Int) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(elo.toString())) }
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val editingBounds = LocalEditingBounds.current
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // Whenever it isn't being edited, the field shows the saved setting.
    LaunchedEffect(elo, focused) { if (!focused) value = TextFieldValue(elo.toString()) }
    val focus = remember { FocusRequester() }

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
            .focusRequester(focus)
            // The click that starts an edit only focuses the field: handled by the field, it would
            // also place the cursor and undo the selection below. Later clicks place it as usual.
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (focused) return@awaitEachGesture
                    down.consume()
                    focus.requestFocus()
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }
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
        MoveList(controller.board.moves, controller.moveClasses, controller.shownPlies, controller::view, Modifier.weight(1f).fillMaxWidth())
        StepArrows(controller.canStepBack, controller.canStepForward, controller::stepBack, controller::stepForward, Modifier.fillMaxWidth().padding(vertical = 6.dp))
        SectionTitle("Engine", expanded = engineShown, onToggle = onToggleEngine)
        if (engineShown) EngineLines(controller.currentInsight, Modifier.fillMaxWidth())
    }
}
