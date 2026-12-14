package dev.chessfriend.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mikepenz.markdown.m3.Markdown
import dev.chessfriend.analysis.MomentKind
import dev.chessfriend.app.AppController
import dev.chessfriend.app.BoardArrow
import dev.chessfriend.app.CoachEntry
import dev.chessfriend.app.EntryKind
import dev.chessfriend.app.GameReview
import dev.chessfriend.app.ReviewMoment
import dev.chessfriend.coach.ReviewChapters
import dev.chessfriend.coach.ReviewText
import dev.chessfriend.core.GameStatus
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color as Paint

// A game review: the coach's account of the game in chapters, beside a board that replays it.

/** One part of the review, ready to show. */
private class Chapter(val index: Int, val title: String, val text: String, val moment: ReviewMoment? = null)

private fun chaptersOf(entry: CoachEntry): List<Chapter> {
    val review = entry.review ?: return listOf(Chapter(0, ReviewText.STORY, ""))
    val text = reviewText(entry) ?: ReviewChapters("", review.moments.map { "" }, "")
    return listOf(Chapter(0, ReviewText.STORY, text.story)) +
        review.moments.mapIndexed { i, m -> Chapter(i + 1, m.title, text.moments.getOrElse(i) { "" }, m) } +
        Chapter(review.moments.size + 1, ReviewText.TAKEAWAYS, text.takeaways)
}

/** The review's text by chapter; null before there is any. */
internal fun reviewText(entry: CoachEntry): ReviewChapters? {
    if (entry.text.isEmpty()) return null
    // A heading still being written would flash up as text of the chapter before it.
    val text = if (entry.streaming && entry.text.substringAfterLast('\n').startsWith("#")) entry.text.substringBeforeLast('\n', "") else entry.text
    return entry.review?.chapters(text)
}

private fun momentColor(moment: ReviewMoment): Paint = when (moment.kind) {
    MomentKind.MISTAKE -> moment.classification?.let(Palette::forClass) ?: Palette.turningPoint
    MomentKind.TURNING_POINT, MomentKind.MISSED_CHANCE -> Palette.turningPoint
    MomentKind.OPPONENT_SLIP, MomentKind.ONLY_MOVE, MomentKind.FINISH -> Palette.fish
}

@Composable
private fun MomentChip(moment: ReviewMoment) {
    val color = momentColor(moment)
    Text(
        moment.label, Modifier.background(color.copy(alpha = 0.18f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
        color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
    )
}

/** How the game stands, under the review's title: `You played Black. White won in 17 moves.` */
private fun summary(controller: AppController, entry: CoachEntry): String {
    val board = controller.board
    val play = controller.settings.play
    val side = if (play.vsEngine) "You played ${(entry.review?.side ?: play.playerColor).displayName}. " else ""
    val status = board.status.takeIf { entry.coversPlies == board.moves.size && entry.review?.finished != false } ?: GameStatus.Ongoing
    val last = board.moves.getOrNull((entry.coversPlies ?: 0) - 1)
    return side + when (status) {
        is GameStatus.Checkmate -> "${status.winner.displayName} won in ${last?.moveNumber} moves."
        GameStatus.Stalemate -> "Stalemate after ${last?.moveNumber} moves."
        is GameStatus.Draw -> "Draw by ${status.reason}."
        is GameStatus.Decided -> "${status.describe().replaceFirstChar { it.uppercase() }}, after ${last?.numberedSan}."
        GameStatus.Ongoing -> "The game up to ${last?.numberedSan}."
    }
}

/** The wide layout's review, in the coach panel's place. */
@Composable
internal fun ReviewPanel(controller: AppController, modifier: Modifier = Modifier) {
    val entry = controller.openReview ?: return
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(entry.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    summary(controller, entry), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            RowButton("Back to Chat", controller::closeReview)
        }
        Spacer(Modifier.height(10.dp))
        val scroll = rememberScrollState()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (chapter in chaptersOf(entry)) {
                    if (chapter.index == controller.reviewChapter) OpenChapter(controller, entry, chapter)
                    else ClosedChapter(entry, chapter) { controller.showChapter(chapter.index) }
                }
                ReviewProblem(controller, entry)
                ReviewChat(controller, entry)
            }
            VerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
        FollowAnswers(controller, entry, scroll)
        Spacer(Modifier.height(8.dp))
        ReviewQuestion(controller)
    }
}

/** Brings a question asked during the review, and its answer, into view. */
@Composable
private fun FollowAnswers(controller: AppController, entry: CoachEntry, scroll: ScrollState) {
    val answer = chatSince(controller, entry).lastOrNull()
    LaunchedEffect(answer?.id, scroll.maxValue) { if (answer?.streaming == true) scroll.scrollTo(scroll.maxValue) }
}

private fun chatSince(controller: AppController, entry: CoachEntry): List<CoachEntry> =
    controller.coachEntries.dropWhile { it.id != entry.id }.filter { it.kind == EntryKind.QUESTION || it.kind == EntryKind.ANSWER }

/** What was asked since the review was written; it's all in the chat too. */
@Composable
private fun ReviewChat(controller: AppController, entry: CoachEntry) {
    for (message in chatSince(controller, entry)) EntryCard(
        message, onCollapse = null,
        onRetry = { controller.retry(message.id) }.takeIf { message.retryable && !controller.coachBusy && message.id == controller.coachEntries.last().id },
    )
}

@Composable
private fun ReviewQuestion(controller: AppController) {
    val moment = controller.openReview?.review?.momentOf(controller.reviewChapter)
    QuestionInput(
        onSend = controller::ask, onStop = controller::stopCoach.takeIf { controller.coachBusy },
        hint = if (moment != null) "Ask about ${moment.title}" else "Ask about this game",
    )
}

/** What went wrong with the review, with a way to try again. */
@Composable
private fun ReviewProblem(controller: AppController, entry: CoachEntry) {
    entry.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
    entry.notices.forEach { Text(it, fontSize = 12.sp, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    if (entry.retryable && !controller.coachBusy) RowButton("Try Again", { controller.retry(entry.id) })
}

private val chapterShape = RoundedCornerShape(10.dp)

@Composable
private fun ClosedChapter(entry: CoachEntry, chapter: Chapter, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 38.dp).clip(chapterShape).background(scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant, chapterShape).clickable(role = Role.Button, onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(chapter.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = scheme.primary, maxLines = 1, softWrap = false)
        chapter.moment?.let { MomentChip(it) }
        Text(
            plainPreview(chapter.text).ifEmpty { if (entry.streaming) "Writing…" else "" }, Modifier.weight(1f),
            fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun OpenChapter(controller: AppController, entry: CoachEntry, chapter: Chapter) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().background(scheme.surfaceContainer, chapterShape)
            .border(1.dp, scheme.outlineVariant, chapterShape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(chapter.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = scheme.primary, maxLines = 1, softWrap = false)
            chapter.moment?.let { MomentChip(it) }
            Spacer(Modifier.weight(1f))
            chapter.moment?.let { m ->
                if (m.chanceBefore != null && m.chanceAfter != null) Text(
                    "Win chance ${m.chanceBefore}% to ${m.chanceAfter}%", fontSize = 12.sp, color = scheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        ChapterText(entry, chapter)
        if (chapter.moment?.betterTitle != null) RowButton(betterLabel(controller, chapter.moment), controller::toggleBetterLine)
    }
}

private fun betterLabel(controller: AppController, moment: ReviewMoment) = if (controller.showingLine) "Back to the Game" else "Show ${moment.betterTitle}"

@Composable
private fun ChapterText(entry: CoachEntry, chapter: Chapter) {
    val scheme = MaterialTheme.colorScheme
    when {
        chapter.text.isNotEmpty() -> SelectionContainer { Markdown(content = chapter.text) }
        entry.streaming -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            Text((entry.status ?: "Writing") + "…", color = scheme.primary, fontSize = 13.sp, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Medium)
        }
        else -> Text("The coach wrote nothing here. You can still replay the game.", fontSize = 13.sp, color = scheme.onSurfaceVariant)
    }
}

/** The wide layout's replay controls, in the game bar's place. */
@Composable
internal fun ReviewBar(controller: AppController, oneRow: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val review = controller.openReview?.review
    if (oneRow) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ReplayButtons(controller, 36.dp)
            ChanceGraph(controller, Modifier.padding(start = 8.dp).weight(1f).height(40.dp))
        }
        return
    }
    Column(
        Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(12.dp))
            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(12.dp)).padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
    ) {
        ChanceGraph(controller, Modifier.fillMaxWidth().height(48.dp))
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ReplayButtons(controller, 36.dp)
            Spacer(Modifier.weight(1f))
            if (review != null) Text(position(review, controller.reviewChapter), fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

private fun position(review: GameReview, chapter: Int) = when (chapter) {
    0 -> ReviewText.STORY
    review.chapterCount - 1 -> ReviewText.TAKEAWAYS
    else -> "Moment $chapter of ${review.moments.size}"
}

@Composable
private fun ReplayButtons(controller: AppController, size: Dp) {
    val review = controller.openReview?.review
    val chapter = controller.reviewChapter
    ReplayButton(AppIcons.First, "Previous Moment", size, enabled = chapter > 0) { controller.showChapter(chapter - 1) }
    ReplayButton(AppIcons.Previous, "Previous Move", size, enabled = controller.canStepBack, onClick = controller::stepBack)
    val atEnd = review != null && !controller.showingLine && controller.shown.moves.size >= review.plies
    val label = when {
        controller.replaying -> "Pause"
        atEnd || (controller.showingLine && !controller.canStepForward) -> "Replay"
        controller.canStepBack -> "Continue"
        else -> "Play"
    }
    Row(
        Modifier.padding(horizontal = 4.dp).width(if (size > 40.dp) 124.dp else 112.dp).height(size).clip(ButtonShape)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(enabled = review != null, role = Role.Button, onClick = controller::toggleReplay),
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = MaterialTheme.colorScheme.onPrimaryContainer
        Icon(if (controller.replaying) AppIcons.Pause else AppIcons.Play, null, Modifier.size(15.dp), tint = color)
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1, softWrap = false)
    }
    ReplayButton(AppIcons.Next, "Next Move", size, enabled = controller.canStepForward, onClick = controller::stepForward)
    ReplayButton(AppIcons.Last, "Next Moment", size, enabled = review != null && chapter < review.chapterCount - 1) { controller.showChapter(chapter + 1) }
}

@Composable
private fun ReplayButton(icon: ImageVector, label: String, size: Dp, enabled: Boolean, onClick: () -> Unit) = Tip(label) {
    Box(
        Modifier.size(size).clip(ButtonShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(if (size > 40.dp) 24.dp else 20.dp), tint = if (enabled) MaterialTheme.colorScheme.primary else Palette.stepDisabled) }
}

/**
 * The student's win chance through the game, with a dot for each moment: the higher,
 * the better for them. A tap goes to the moment or move there; dragging runs through the game.
 */
@Composable
private fun ChanceGraph(controller: AppController, modifier: Modifier) {
    val review = controller.openReview?.review
    val scheme = MaterialTheme.colorScheme
    val shownPlies = controller.shownPlies
    val chapter = controller.reviewChapter
    val current by rememberUpdatedState(review)
    val last = (review?.plies ?: 0).coerceAtLeast(1)
    val edge = 8.dp
    Canvas(
        modifier.clip(RoundedCornerShape(6.dp)).background(scheme.surfaceContainerHighest)
            .semantics { contentDescription = "Your win chance through the game" }
            .pointerInput(controller) {
                detectTapGestures { at ->
                    val r = current ?: return@detectTapGestures
                    val ply = plyAt(at.x, size.width.toFloat(), edge.toPx(), r.plies)
                    val step = (size.width - 2 * edge.toPx()) / r.plies.coerceAtLeast(1)
                    val near = r.moments.indices.minByOrNull { abs(r.moments[it].ply - ply) }
                        ?.takeIf { abs(r.moments[it].ply - ply) * step <= 14.dp.toPx() }
                    if (near != null) controller.showChapter(near + 1) else controller.view(ply)
                }
            }
            .pointerInput(controller) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    current?.let { controller.view(plyAt(change.position.x, size.width.toFloat(), edge.toPx(), it.plies)) }
                }
            },
    ) {
        fun x(ply: Int) = edge.toPx() + (size.width - 2 * edge.toPx()) * ply / last
        fun y(chance: Float) = edge.toPx() + (size.height - 2 * edge.toPx()) * (1 - chance / 100f)
        val chances = review?.chances.orEmpty()
        if (chances.isNotEmpty()) {
            val curve = Path()
            chances.forEachIndexed { i, c -> if (i == 0) curve.moveTo(x(0), y(c)) else curve.lineTo(x(i), y(c)) }
            val area = Path().apply {
                moveTo(x(0), size.height)
                chances.forEachIndexed { i, c -> lineTo(x(i), y(c)) }
                lineTo(x(chances.lastIndex), size.height)
                close()
            }
            drawPath(area, scheme.onSurface.copy(alpha = 0.14f))
            drawPath(curve, scheme.onSurface, style = Stroke(1.5.dp.toPx()))
        }
        drawLine(
            scheme.onSurfaceVariant.copy(alpha = 0.6f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
        )
        if (review == null) return@Canvas
        val head = x(shownPlies.coerceAtMost(last))
        drawLine(scheme.primary, Offset(head, 0f), Offset(head, size.height), 2.dp.toPx())
        review.moments.forEachIndexed { i, m ->
            val at = Offset(x(m.ply), y(chances.getOrElse(m.ply) { 50f }))
            if (i + 1 == chapter) drawCircle(scheme.onSurface, 8.dp.toPx(), at)
            drawCircle(scheme.surface, 6.5.dp.toPx(), at)
            drawCircle(momentColor(m), 5.dp.toPx(), at)
        }
    }
}

private fun plyAt(x: Float, width: Float, edge: Float, plies: Int): Int =
    ((x - edge) / (width - 2 * edge).coerceAtLeast(1f) * plies).roundToInt().coerceIn(0, plies)

/** What the two arrows on the board mean; shown only while there are two. */
@Composable
internal fun ArrowLegend(arrows: List<BoardArrow>, modifier: Modifier = Modifier) {
    if (arrows.size < 2) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        for (arrow in arrows) Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(14.dp, 5.dp).background(Palette.forArrow(arrow.kind), RoundedCornerShape(2.dp)))
            Text(
                if (arrow.kind == BoardArrow.Kind.PLAYED) "Played" else "Better",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
            )
        }
    }
}

/** The phone's top bar during a review: what's on the board, and the way out. */
@Composable
internal fun ReviewTopBar(controller: AppController) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { TurnBadge(turnStateOf(controller), Modifier.height(32.dp)) }
        ArrowLegend(controller.boardArrows, Modifier.padding(horizontal = 8.dp))
        IconButton(controller::closeReview, Modifier.size(48.dp)) { Icon(AppIcons.Close, "Close Review") }
    }
}

/** The phone's review, from the board down: the graph, the chapter being read, and the replay controls. */
@Composable
internal fun PhoneReview(controller: AppController, modifier: Modifier = Modifier) {
    val entry = controller.openReview ?: return
    val scheme = MaterialTheme.colorScheme
    val chapters = chaptersOf(entry)
    val chapter = chapters.getOrElse(controller.reviewChapter) { chapters.first() }
    Column(modifier.padding(horizontal = 10.dp)) {
        ChanceGraph(controller, Modifier.fillMaxWidth().padding(top = 6.dp).height(44.dp))
        Spacer(Modifier.height(8.dp))
        val scroll = rememberScrollState()
        // Each chapter is read from its top.
        LaunchedEffect(chapter.index) { scroll.scrollTo(0) }
        FollowAnswers(controller, entry, scroll)
        Column(
            Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(scheme.surfaceContainer)
                .border(1.dp, scheme.outlineVariant, RoundedCornerShape(14.dp)).verticalScroll(scroll).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(chapter.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = scheme.primary, maxLines = 1, softWrap = false)
                chapter.moment?.let { MomentChip(it) }
                Spacer(Modifier.weight(1f))
                chapter.moment?.takeIf { it.betterTitle != null }?.let { m ->
                    Text(
                        betterLabel(controller, m),
                        Modifier.clip(ButtonShape).clickable(role = Role.Button, onClick = controller::toggleBetterLine).padding(horizontal = 6.dp, vertical = 10.dp),
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = scheme.primary, maxLines = 1, softWrap = false,
                    )
                }
            }
            ChapterText(entry, chapter)
            ReviewProblem(controller, entry)
            ReviewChat(controller, entry)
            if (!entry.streaming) ReviewQuestion(controller)
        }
        Row(
            Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
        ) { ReplayButtons(controller, 48.dp) }
    }
}

/** Offered in the chat once the game is over. */
@Composable
internal fun GameOverCard(controller: AppController, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().background(scheme.surfaceContainerHigh, chapterShape).border(1.dp, scheme.outlineVariant, chapterShape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(controller.board.status.describe().replaceFirstChar { it.uppercase() }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = scheme.primary)
        Text("Want to go through it together? We'll replay the game and stop at the moments that mattered.", fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ReviewGameButton(controller)
            // Nothing on the board stops the game: it can go on from here, also a pasted one.
            if (controller.board.status is GameStatus.Decided) RowButton("Play On", controller::undo, enabled = controller.canUndo)
        }
    }
}

@Composable
internal fun ReviewGameButton(controller: AppController) = RowButton(
    "Review Game", controller::reviewGame, enabled = !controller.coachBusy, style = RowButtonStyle.Tonal,
    leading = { Icon(AppIcons.ReviewGame, null, Modifier.size(16.dp)) },
)

/** True when the game is over and hasn't been reviewed yet. */
internal val AppController.offersReview: Boolean
    get() = board.status.isOver && canReviewGame && currentReview == null
