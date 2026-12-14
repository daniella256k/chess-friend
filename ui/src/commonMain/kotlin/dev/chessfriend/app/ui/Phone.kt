package dev.chessfriend.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Phones in portrait, and tablets in portrait (a big board on top suits them
 * better than squeezed columns). The desktop window is at least 900 dp wide,
 * so desktop always gets the wide layout. Phones are locked to portrait (see MainActivity).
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
    onPastePgn: () -> Unit,
    onManageCoaches: () -> Unit,
    coachOpenAtStart: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    // Bounded: a fling can make the spring overshoot, and a negative corner radius crashes.
    val progress = remember { Animatable(if (coachOpenAtStart) 1f else 0f).apply { updateBounds(0f, 1f) } }
    var optionsOpen by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sheet = remember(progress, scope, constraints.maxHeight) { CoachSheet(progress, scope, constraints.maxHeight.toFloat()) }
        val slots = remember { BoardSlots() }
        val p = progress.value.coerceIn(0f, 1f)
        Box(Modifier.fillMaxSize().onGloballyPositioned { slots.origin = it.positionInRoot() }) {
            // Both screens are laid out with an empty slot where the board goes; one board
            // is then drawn on top, moving and shrinking between the two slots as the sheet moves.
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - progress.value }) {
                PlayScreen(
                    controller, engineShown, onToggleEngine,
                    sheet = sheet,
                    slots = slots,
                    onOpenOptions = { optionsOpen = true },
                    onOpenSettings = onOpenSettings,
                    onPastePgn = onPastePgn,
                )
            }
            if (p > 0f) {
                // Blocks touches to the board screen underneath while the coach is (partly) up.
                Box(Modifier.fillMaxSize().pointerInput(Unit) {}) {
                    CoachScreen(controller, sheet, slots, progress::value, onOpenSettings, onManageCoaches)
                }
            }
            MorphingBoard(controller, sheet, slots, p)
        }
        if (optionsOpen) GameOptions(controller, onClose = { optionsOpen = false })
    }
    // A review plays on the big board: opened from the coach sheet, it puts the sheet away.
    val reviewing = controller.openReview != null
    LaunchedEffect(reviewing) { if (reviewing) progress.animateTo(0f, SheetSpring) }
    PlatformBackHandler(enabled = reviewing) { controller.closeReview() }
    // Back closes what's open, most recent first, before it leaves the app.
    PlatformBackHandler(enabled = progress.targetValue > 0f) { scope.launch { progress.animateTo(0f, SheetSpring) } }
    PlatformBackHandler(enabled = optionsOpen) { optionsOpen = false }
}

@Composable
private fun PlayScreen(
    controller: AppController,
    engineShown: Boolean,
    onToggleEngine: () -> Unit,
    sheet: CoachSheet,
    slots: BoardSlots,
    onOpenOptions: () -> Unit,
    onOpenSettings: () -> Unit,
    onPastePgn: () -> Unit,
) {
    val onOpenCoach = sheet::open
    val reviewing = controller.openReview != null
    val board = controller.shown
    val settings = controller.settings
    val topColor = if (controller.flipped) Color.WHITE else Color.BLACK
    // No eval to show without an engine; the bar would sit at 50/50.
    val showEval = settings.board.showEvalBar && controller.engineStatus is EngineStatus.Ready && !reviewing
    Column(Modifier.fillMaxSize()) {
        if (reviewing) ReviewTopBar(controller) else TopBar(controller, onOpenOptions, onOpenSettings)
        // The board gets what's left after the bars, the move strip and a usable coach card.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val rim = 24.dp
            // A review has nothing below its card, but the card comes with a graph and the replay controls.
            val moveStrip = if (reviewing) 122.dp else 52.dp
            val coachCard = if (reviewing) 120.dp else 109.dp
            val besideBoard = (if (showEval) 20.dp else 0.dp) + rim * 2 + moveStrip
            val boardSide = minOf(maxWidth - 12.dp, maxHeight - besideBoard - coachCard).coerceAtLeast(160.dp)
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (showEval) {
                        EvalStrip(controller.currentInsight, controller.flipped, Modifier.width(boardSide).height(14.dp))
                        Spacer(Modifier.height(6.dp))
                    }
                    RimmedBoard(board.moves, topColor, rim, Modifier.width(boardSide)) {
                        // The board itself is drawn by MorphingBoard, over this slot.
                        Spacer(Modifier.size(boardSide).onGloballyPositioned { slots.play = it.boundsInRoot() })
                    }
                }
                if (reviewing) {
                    PhoneReview(controller, Modifier.weight(1f).fillMaxWidth())
                    return@Column
                }
                Box(Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) {
                    MoveStrip(controller, engineShown, onToggleEngine, tight = true)
                }
                CoachPeek(controller, sheet, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp))
            }
        }
        if (reviewing) return@Column
        Box(Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp)) {
            QuestionInput(onSend = { controller.ask(it); onOpenCoach() })
        }
        Spacer(Modifier.height(6.dp))
        BottomBar(controller, onOpenCoach, onPastePgn)
    }
}

@Composable
private fun TopBar(controller: AppController, onOpenOptions: () -> Unit, onOpenSettings: () -> Unit) {
    val play = controller.settings.play
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp)) {
        // On the smallest phones the arrow makes way for the badge's text.
        val showArrow = maxWidth >= 370.dp
        Column {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                // The badge only gets what the buttons leave, so a long state can't push them off the screen.
                Box(Modifier.weight(1f).padding(end = 4.dp)) {
                    TurnBadge(turnStateOf(controller), Modifier.height(32.dp))
                }
                OpponentPill(play, showArrow, onOpenOptions)
                IconButton(onOpenSettings, Modifier.size(48.dp)) { Icon(AppIcons.Settings, "Settings") }
            }
            controller.engineProblem?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(it, Modifier.weight(1f, fill = false), fontSize = 12.sp, color = MaterialTheme.colorScheme.error, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (controller.canRestartEngine) RestartEngineButton(controller, Modifier.height(40.dp))
                }
            }
        }
    }
}

/** Who you play against, as in the desktop's game bar; a tap opens the Game panel. */
@Composable
private fun OpponentPill(play: PlaySettings, showArrow: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.height(40.dp).clip(ButtonShape).background(scheme.surfaceContainer).border(1.dp, scheme.outlineVariant, ButtonShape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        OpponentIcon(play.opponent, 24.dp)
        Text(play.opponent.displayName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (play.vsEngine) Text("${play.elo}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = scheme.primary, maxLines = 1)
        if (showArrow) Icon(AppIcons.Down, null, Modifier.size(14.dp), tint = scheme.onSurfaceVariant)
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
private fun CoachPeek(controller: AppController, sheet: CoachSheet, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    val latest = controller.coachEntries.lastOrNull()
    Column(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = sheet::open)
            .then(sheet.dragModifier())
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Handle()
        if (controller.offersReview && latest?.streaming != true) {
            Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Want to go through the game together?", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(4.dp))
                ReviewGameButton(controller)
            }
            return@Column
        }
        if (latest == null) {
            // Nothing said yet: the invitation sits in the middle of the card.
            Column(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Make a move and I'll talk you through it.",
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                )
                controller.configProblem()?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, textAlign = TextAlign.Center)
                }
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
            ?: chatText(latest).ifEmpty { if (latest.streaming) (latest.status ?: "Thinking") + "…" else "" }
        Text(
            plainPreview(body), Modifier.weight(1f, fill = false),
            fontSize = 14.sp, lineHeight = 20.sp, overflow = TextOverflow.Ellipsis,
            color = if (latest.error != null) MaterialTheme.colorScheme.error
            else if (latest.kind == EntryKind.QUESTION) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        val hint = if (latest.retryable && !latest.streaming) "Didn't finish. Open the chat to retry" else "Tap or swipe up for the full chat"
        Text(hint, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** Markdown as one plain paragraph, for a preview. */
internal fun plainPreview(markdown: String): String =
    markdown.lineSequence()
        .map { it.trim().trimStart('#', '-', '*', '>', ' ').replace("**", "").replace("__", "").replace("`", "") }
        .filter { it.isNotEmpty() }
        .joinToString(" ")

/** The coach open: a board thumbnail with the game state on top, the full coach panel below. */
@Composable
private fun CoachScreen(controller: AppController, sheet: CoachSheet, slots: BoardSlots, progress: () -> Float, onOpenSettings: () -> Unit, onManageCoaches: () -> Unit) {
    val onClose = sheet::close
    val board = controller.shown
    Column(Modifier.fillMaxSize()) {
        // Dragging the top row down pulls the sheet back down, like the handle.
        Row(
            Modifier.fillMaxWidth().then(sheet.dragModifier()).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The board shrinks into this slot (see MorphingBoard); tapping it goes back.
            Spacer(Modifier.size(132.dp).onGloballyPositioned { slots.coach = it.boundsInRoot() })
            Spacer(Modifier.width(14.dp))
            Column(Modifier.graphicsLayer { alpha = progress() }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TurnBadge(turnStateOf(controller), Modifier.height(32.dp))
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
            controller, onOpenSettings, onManageCoaches,
            Modifier.weight(1f).fillMaxWidth()
                // The panel slides up from the bottom edge as the sheet opens.
                .graphicsLayer { translationY = (1f - progress()) * size.height }
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            onCollapse = onClose,
            collapseDrag = sheet.dragModifier(),
        )
    }
}

/** Where the board sits on each screen, in root coordinates; null until laid out. */
internal class BoardSlots {
    var play by mutableStateOf<Rect?>(null)
    var coach by mutableStateOf<Rect?>(null)
    var origin by mutableStateOf(Offset.Zero)
}

/**
 * The one board on the phone layout. At [p] = 0 it fills the play screen's slot
 * and takes moves; as the coach sheet opens it glides and shrinks into the
 * coach screen's thumbnail slot, where a tap or a drag down brings it back.
 */
@Composable
private fun MorphingBoard(controller: AppController, sheet: CoachSheet, slots: BoardSlots, p: Float) {
    val from = slots.play ?: return
    val to = slots.coach ?: from
    val rect = lerp(from, to, p).translate(-slots.origin)
    val board = controller.shown
    val settings = controller.settings
    val side = with(LocalDensity.current) { rect.width.toDp() }
    val atRest = p == 0f
    Box(
        Modifier
            .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
            .size(side)
            .clip(RoundedCornerShape((6 * p).dp))
            .then(if (atRest) Modifier else Modifier.clickable(onClick = sheet::close).then(sheet.dragModifier())),
    ) {
        ChessBoard(
            fen = board.fen,
            flipped = controller.flipped,
            lastMove = board.lastMove?.let { it.move.from to it.move.to },
            interactive = atRest && controller.humanToMove,
            showCoordinates = settings.board.showCoordinates && p < 0.5f,
            showLegalMoves = atRest && settings.board.showLegalMoves,
            onMove = controller::onUserMove,
            modifier = Modifier.fillMaxSize(),
            arrows = if (atRest) controller.boardArrows else emptyList(),
        )
    }
}

private val SheetSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

/**
 * The coach sheet's position, 0 (board) to 1 (coach), shared by everything
 * that can drag it: it follows the finger, then springs open or shut
 * depending on how far and how fast it was flung.
 */
internal class CoachSheet(private val progress: Animatable<Float, *>, private val scope: CoroutineScope, private val heightPx: Float) {
    fun open() { scope.launch { progress.animateTo(1f, SheetSpring) } }
    fun close() { scope.launch { progress.animateTo(0f, SheetSpring) } }

    private fun dragBy(deltaPx: Float) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            progress.snapTo((progress.value - deltaPx / heightPx).coerceIn(0f, 1f))
        }
    }

    private suspend fun settle(velocityPx: Float) {
        val fling = 600f // px/s: a quick flick decides, whatever the distance
        val target = when {
            velocityPx < -fling -> 1f
            velocityPx > fling -> 0f
            else -> if (progress.value > 0.5f) 1f else 0f
        }
        progress.animateTo(target, SheetSpring, initialVelocity = -velocityPx / heightPx)
    }

    @Composable
    fun dragModifier(): Modifier {
        val state = rememberDraggableState { dragBy(it) }
        return Modifier.draggable(state, Orientation.Vertical, onDragStopped = { settle(it) })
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
private fun BottomBar(controller: AppController, onOpenCoach: () -> Unit, onPastePgn: () -> Unit) {
    val side = controller.settings.play.playerColor
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(scheme.surfaceContainerLow)) {
        HorizontalDivider(color = scheme.outlineVariant)
        // Equal shares, so the row doesn't shift when the side's name changes.
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
            val item = Modifier.weight(1f)
            BarItem("Undo", controller::undo, item, enabled = controller.canUndo) { BarIcon(AppIcons.Undo) }
            // Says which side you play; a tap switches to the other.
            BarItem(side.displayName, controller::swapSide, item, action = "Switch to ${side.opposite.displayName}") {
                SideTile(side, 24.dp)
                Spacer(Modifier.width(4.dp))
                Icon(AppIcons.SwapAcross, null, Modifier.size(14.dp), tint = scheme.onSurfaceVariant)
            }
            NewGameAsker(controller, item) { onNewGame ->
                BarItem("New Game", onNewGame, Modifier.fillMaxWidth()) {
                    Box(Modifier.size(38.dp, 24.dp).background(scheme.primaryContainer, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                        Icon(AppIcons.New, null, Modifier.size(18.dp), tint = scheme.onPrimaryContainer)
                    }
                }
            }
            MoreItem(controller, onOpenCoach, onPastePgn, item)
        }
    }
}

@Composable
private fun MoreItem(controller: AppController, onOpenCoach: () -> Unit, onPastePgn: () -> Unit, modifier: Modifier) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var resigning by remember { mutableStateOf(false) }
    @Composable
    fun Item(icon: ImageVector, text: String, enabled: Boolean = true, onClick: () -> Unit) = DropdownMenuItem(
        text = { Text(text) }, enabled = enabled, onClick = { menu = false; onClick() },
        leadingIcon = { Icon(icon, null, Modifier.size(19.dp)) },
    )
    Box(modifier) {
        BarItem("More", { menu = true }, Modifier.fillMaxWidth()) { BarIcon(AppIcons.More) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            Item(AppIcons.Document, "Copy PGN", enabled = controller.board.moves.isNotEmpty()) {
                scope.launch { clipboard.setClipEntry(plainTextClip(controller.pgn())) }
            }
            Item(AppIcons.Paste, "Paste PGN", onClick = onPastePgn)
            ReviewMenuItems(controller, onPick = { menu = false }, onAsked = onOpenCoach)
            Item(AppIcons.Resign, "Resign", enabled = controller.canResign) { resigning = true }
            Item(AppIcons.Clear, "Clear Chat", enabled = controller.coachEntries.isNotEmpty()) { clearing = true }
        }
        ClearChatPrompt(controller, clearing, onDone = { clearing = false })
        ResignPrompt(controller, resigning, onDone = { resigning = false })
    }
}

@Composable
private fun BarIcon(icon: ImageVector) = Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun BarItem(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** What a tap does, for screen readers, where the label doesn't say it. */
    action: String? = null,
    icon: @Composable () -> Unit,
) {
    Column(
        modifier.heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClickLabel = action, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f)
            .padding(horizontal = 2.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(Modifier.height(24.dp), verticalAlignment = Alignment.CenterVertically) { icon() }
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** Opponent and side, as a panel from the bottom: the phone's version of desktop's play buttons and Elo field. */
@Composable
private fun GameOptions(controller: AppController, onClose: () -> Unit) {
    Scrim(onClose) {
        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().keepTaps(),
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            val play = controller.settings.play
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Handle(Modifier.swipe(onDown = onClose))
                Text("Game", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                SectionTitle("Opponent")
                OpponentPicker(play.opponent) {
                    val s = controller.settings
                    controller.saveSettings(s.copy(play = s.play.copy(opponent = it)))
                }
                // Moves in steps of 10 while dragging; saved when the drag ends.
                var elo by remember(play.opponent, play.elo) { mutableFloatStateOf(play.elo.toFloat()) }
                val range = play.opponent.eloRange
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                Row {
                    Text("Strength (Elo)", Modifier.weight(1f), fontSize = 14.sp, color = if (play.vsEngine) MaterialTheme.colorScheme.onSurface else muted)
                    Text(
                        "${(elo / 10).roundToInt() * 10}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        color = if (play.vsEngine) MaterialTheme.colorScheme.primary else muted,
                    )
                }
                SlimSlider(
                    value = elo,
                    onValueChange = { elo = it },
                    onValueChangeFinished = {
                        val s = controller.settings
                        controller.saveSettings(s.copy(play = s.play.withElo((elo / 10).roundToInt() * 10)))
                    },
                    valueRange = range.first.toFloat()..range.last.toFloat(),
                    enabled = play.vsEngine,
                )
                SectionTitle("Your side")
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    SideTile(play.playerColor, 28.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(play.playerColor.displayName, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    RowButton(
                        "Switch to ${play.playerColor.opposite.displayName}", controller::swapSide,
                        leading = { Icon(AppIcons.SwapAcross, null, Modifier.size(16.dp)) },
                    )
                }
                Button(onClose, Modifier.align(Alignment.End).heightIn(min = 48.dp), shape = ButtonShape) { Text("Done") }
            }
        }
    }
}

/** For a panel on a [Scrim]: taps on its empty space stay on it, instead of reaching the backdrop and closing it. */
internal fun Modifier.keepTaps(): Modifier = pointerInput(Unit) { detectTapGestures {} }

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
