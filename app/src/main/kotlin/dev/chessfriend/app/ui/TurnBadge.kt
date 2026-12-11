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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chessfriend.core.Color
import dev.chessfriend.core.GameStatus
import dev.chessfriend.core.Piece
import dev.chessfriend.core.PieceType
import androidx.compose.ui.graphics.Color as UiColor

/** What the turn badge shows. */
sealed interface TurnState {
    data class ToMove(val side: Color, val inCheck: Boolean) : TurnState
    data class Thinking(val side: Color) : TurnState
    data class Checkmate(val winner: Color) : TurnState
    data class Drawn(val reason: String) : TurnState
}

private val Gold = UiColor(0xFFE0B97A)
private val CheckRed = UiColor(0xFFE0402F)

/** A pill above the board saying whose turn it is. */
@Composable
fun TurnBadge(state: TurnState, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val accent = when (state) {
        is TurnState.ToMove -> if (state.inCheck) CheckRed else Gold
        is TurnState.Thinking -> scheme.tertiary
        is TurnState.Checkmate -> Gold
        is TurnState.Drawn -> scheme.secondary
    }
    val shape = RoundedCornerShape(50)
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                when (s) {
                    is TurnState.ToMove -> {
                        Text(
                            buildAnnotatedString {
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accent)) { append(s.side.displayName) }
                                withStyle(SpanStyle(color = scheme.onSurface)) { append(" to move") }
                            },
                            fontSize = 15.sp, maxLines = 1,
                        )
                        if (s.inCheck) Text("Check!", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = CheckRed, maxLines = 1)
                    }
                    is TurnState.Thinking -> {
                        Text(
                            buildAnnotatedString {
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accent)) { append("Stockfish") }
                                withStyle(SpanStyle(color = scheme.onSurface, fontStyle = FontStyle.Italic)) { append(" is thinking") }
                            },
                            fontSize = 15.sp, maxLines = 1,
                        )
                        ThinkingDots(accent)
                    }
                    is TurnState.Checkmate -> {
                        Text(
                            buildAnnotatedString {
                                withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold, color = Gold)) { append("Checkmate!") }
                                withStyle(SpanStyle(color = scheme.onSurface)) { append(" ${s.winner.displayName} wins") }
                            },
                            fontSize = 15.sp, maxLines = 1,
                        )
                        Sparkle(Gold)
                    }
                    is TurnState.Drawn -> {
                        Text(
                            buildAnnotatedString {
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accent)) { append("½–½ ") }
                                withStyle(SpanStyle(color = scheme.onSurface)) { append(s.reason) }
                            },
                            fontSize = 15.sp, maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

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

fun turnStateOf(status: GameStatus, sideToMove: Color, thinking: Boolean, lastSan: String?): TurnState = when (status) {
    GameStatus.Ongoing ->
        if (thinking) TurnState.Thinking(sideToMove)
        else TurnState.ToMove(sideToMove, inCheck = lastSan?.endsWith("+") == true)
    is GameStatus.Checkmate -> TurnState.Checkmate(status.winner)
    GameStatus.Stalemate -> TurnState.Drawn("Stalemate")
    is GameStatus.Draw -> TurnState.Drawn("Draw by ${status.reason}")
}
