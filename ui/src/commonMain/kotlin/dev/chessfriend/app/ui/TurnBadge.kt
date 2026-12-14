package dev.chessfriend.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chessfriend.analysis.MoveClass
import dev.chessfriend.app.AppController
import dev.chessfriend.core.Color
import dev.chessfriend.core.GameStatus
import dev.chessfriend.core.Piece
import dev.chessfriend.core.PieceType
import androidx.compose.ui.graphics.Color as UiColor

/** What the turn badge shows. */
sealed interface TurnState {
    data class ToMove(val side: Color, val inCheck: Boolean) : TurnState
    data class Thinking(val side: Color, val opponent: String) : TurnState
    data class Checkmate(val winner: Color) : TurnState
    data class Drawn(val reason: String) : TurnState
    /** Won without checkmate; [how] (`by resignation`) is null when it isn't known. */
    data class Won(val winner: Color, val how: String?) : TurnState
    /** An earlier position is on screen: the one after [move], or the start when null. */
    data class LookingBack(val move: String?) : TurnState
    /** In a game review: the position before one of its moments. */
    data class BeforeMoment(val move: String) : TurnState
    /** In a game review: a line that could have been played, up to [move]. */
    data class BetterLine(val move: String) : TurnState
}

private val Gold = UiColor(0xFFE0B97A)
private val CheckRed = UiColor(0xFFE0402F)

/** A rounded badge above the board saying whose turn it is. */
@Composable
fun TurnBadge(state: TurnState, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val accent = when (state) {
        is TurnState.ToMove -> if (state.inCheck) CheckRed else Gold
        is TurnState.Thinking -> scheme.tertiary
        is TurnState.Checkmate, is TurnState.Won -> Gold
        is TurnState.Drawn, is TurnState.LookingBack, is TurnState.BeforeMoment -> scheme.secondary
        is TurnState.BetterLine -> Palette.forClass(MoveClass.BEST)
    }
    val shape = TurnBadgeShape
    Box(
        modifier
            .fillMaxHeight()
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.22f), scheme.surfaceContainerHigh)))
            .border(1.dp, accent.copy(alpha = 0.55f), shape)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        AnimatedContent(
            targetState = state,
            transitionSpec = { (fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.9f)) togetherWith fadeOut(tween(120)) },
            contentKey = { it::class to (it as? TurnState.ToMove)?.side },
        ) { s ->
            when (s) {
                is TurnState.ToMove -> {
                    val toMove = buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accent)) { append(s.side.displayName) }
                        withStyle(SpanStyle(color = scheme.onSurface)) { append(" to move") }
                    }
                    val check = AnnotatedString("Check!", SpanStyle(fontWeight = FontWeight.ExtraBold, color = CheckRed))
                    if (s.inCheck) FirstThatFits({ BadgeRow { BadgeText(toMove); BadgeText(check) } }, { TwoLines(check, toMove) })
                    else BadgeText(toMove)
                }
                is TurnState.LookingBack -> BadgeText(
                    if (s.move == null) AnnotatedString("Start position", SpanStyle(color = scheme.onSurface))
                    else buildAnnotatedString {
                        withStyle(SpanStyle(color = scheme.onSurface)) { append("After ") }
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accent)) { append(s.move) }
                    },
                )
                is TurnState.BeforeMoment -> BadgeText(labelled("Before ", s.move, accent))
                is TurnState.BetterLine -> BadgeText(labelled("Better: ", s.move, accent))
                is TurnState.Thinking -> {
                    val name = AnnotatedString(s.opponent, SpanStyle(fontWeight = FontWeight.Bold, color = accent))
                    val thinking = buildAnnotatedString {
                        append(name)
                        withStyle(SpanStyle(color = scheme.onSurface, fontStyle = FontStyle.Italic)) { append(" is thinking") }
                    }
                    FirstThatFits(
                        { BadgeRow { BadgeText(thinking); ThinkingDots(accent) } },
                        { BadgeRow { BadgeText(name, Modifier.weight(1f, fill = false)); ThinkingDots(accent) } },
                    )
                }
                is TurnState.Checkmate -> {
                    val mate = AnnotatedString("Checkmate!", SpanStyle(fontWeight = FontWeight.ExtraBold, color = Gold))
                    val wins = AnnotatedString("${s.winner.displayName} wins", SpanStyle(color = scheme.onSurface))
                    FirstThatFits(
                        { BadgeRow { BadgeText(mate + AnnotatedString(" ") + wins); Sparkle(Gold) } },
                        { BadgeRow { TwoLines(mate, wins, Modifier.weight(1f, fill = false)); Sparkle(Gold) } },
                    )
                }
                is TurnState.Won -> {
                    val wins = AnnotatedString("${s.winner.displayName} wins", SpanStyle(fontWeight = FontWeight.Bold, color = accent))
                    val how = s.how?.let { AnnotatedString(it, SpanStyle(color = scheme.onSurface)) }
                    if (how == null) BadgeText(wins)
                    else FirstThatFits({ BadgeText(wins + AnnotatedString(" ") + how) }, { TwoLines(wins, how) })
                }
                is TurnState.Drawn -> {
                    val score = AnnotatedString("½–½", SpanStyle(fontWeight = FontWeight.Bold, color = accent))
                    val reason = AnnotatedString(s.reason, SpanStyle(color = scheme.onSurface))
                    val isDraw = AnnotatedString(" Draw", SpanStyle(color = scheme.onSurface))
                    // "Draw by threefold repetition" splits into "½–½ Draw" over "threefold repetition".
                    val why = AnnotatedString(s.reason.removePrefix(DRAW_BY), SpanStyle(color = scheme.onSurface))
                    FirstThatFits(
                        { BadgeText(score + AnnotatedString(" ") + reason) },
                        { TwoLines(score + isDraw, why) },
                    )
                }
            }
        }
    }
}

@Composable
private fun labelled(label: String, move: String, accent: UiColor): AnnotatedString {
    val plain = MaterialTheme.colorScheme.onSurface
    return buildAnnotatedString {
        withStyle(SpanStyle(color = plain)) { append(label) }
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accent)) { append(move) }
    }
}

@Composable
private fun BadgeRow(content: @Composable RowScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp), content = content)
}

@Composable
private fun BadgeText(text: AnnotatedString, modifier: Modifier = Modifier) {
    Text(text, modifier, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** The compact form of a long state: two small lines in the height of one. */
@Composable
private fun TwoLines(top: AnnotatedString, bottom: AnnotatedString, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(top, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(bottom, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Shows [full] if it fits the width on offer, otherwise [compact]. */
@Composable
private fun FirstThatFits(full: @Composable () -> Unit, compact: @Composable () -> Unit) {
    Layout(contents = listOf(full, compact)) { (fulls, compacts), constraints ->
        val fits = fulls.single().maxIntrinsicWidth(Constraints.Infinity) <= constraints.maxWidth
        val placeable = (if (fits) fulls else compacts).single().measure(constraints)
        layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }
}

private const val DRAW_BY = "Draw by "

/** Three dots that bounce in turn. */
@Composable
private fun ThinkingDots(color: UiColor) {
    val t = rememberInfiniteTransition()
    val phase by t.animateFloat(0f, 3f, infiniteRepeatable(tween(1100, easing = LinearEasing)))
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            // Each dot rises during its third of the cycle.
            val local = ((phase - i + 3f) % 3f).coerceIn(0f, 1f)
            val lift = kotlin.math.sin(local * Math.PI).toFloat()
            Box(
                Modifier
                    .size(5.dp)
                    .graphicsLayer { translationY = -lift * 4f * density; alpha = 0.45f + 0.55f * lift }
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}

/** A twinkling four-point star, drawn as text so no emoji font is needed. */
@Composable
private fun Sparkle(color: UiColor) {
    val t = rememberInfiniteTransition()
    val s by t.animateFloat(0.7f, 1.15f, infiniteRepeatable(tween(600), RepeatMode.Reverse))
    Row {
        Spacer(Modifier.width(1.dp))
        Text("✦", color = color, fontSize = 14.sp, modifier = Modifier.graphicsLayer { scaleX = s; scaleY = s; rotationZ = (s - 0.7f) * 60f })
    }
}

/** The badge for what's on screen: the game's state, or the move reached while looking back. */
fun turnStateOf(controller: AppController): TurnState {
    val board = controller.board
    if (controller.showingLine) controller.shown.lastMove?.let { return TurnState.BetterLine(it.numberedSan) }
    controller.momentOnBoard?.let { return TurnState.BeforeMoment(it.title) }
    return if (controller.lookingBack) TurnState.LookingBack(controller.shown.lastMove?.numberedSan)
    else turnStateOf(board.status, board.sideToMove, controller.engineThinking, controller.settings.play.opponent.displayName, board.lastMove?.san)
}

fun turnStateOf(status: GameStatus, sideToMove: Color, thinking: Boolean, opponent: String, lastSan: String?): TurnState = when (status) {
    GameStatus.Ongoing ->
        if (thinking) TurnState.Thinking(sideToMove, opponent)
        else TurnState.ToMove(sideToMove, inCheck = lastSan?.endsWith("+") == true)
    is GameStatus.Checkmate -> TurnState.Checkmate(status.winner)
    GameStatus.Stalemate -> TurnState.Drawn("Stalemate")
    is GameStatus.Draw -> TurnState.Drawn(DRAW_BY + status.reason)
    is GameStatus.Decided -> status.winner?.let { TurnState.Won(it, status.how?.phrase) }
        ?: TurnState.Drawn(status.describe().replaceFirstChar { it.uppercase() })
}
