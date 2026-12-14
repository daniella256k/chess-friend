package dev.chessfriend.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chessfriend.app.AppController
import dev.chessfriend.config.Opponent
import dev.chessfriend.core.Color
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color as Paint

private val barShape = RoundedCornerShape(12.dp)
private val itemShape = RoundedCornerShape(8.dp)

/**
 * The wide layout's bar under the board: who's playing on the left, what you
 * can do on the right. As the board gets narrower the actions give up their
 * labels first; who plays which side stays readable.
 */
@Composable
internal fun GameBar(controller: AppController, onPastePgn: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val actionLabels = maxWidth >= 625.dp
        val resignLabel = maxWidth >= 690.dp
        val newGameLabel = maxWidth >= 570.dp
        Row(
            Modifier.fillMaxWidth().height(48.dp)
                .background(MaterialTheme.colorScheme.surfaceContainer, barShape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, barShape)
                .padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SideButton(controller)
            // Takes what's left, so a long name is cut short before anything is pushed out of the bar.
            Box(Modifier.weight(1f)) { OpponentButton(controller) }
            BarButton(AppIcons.Undo, "Undo", controller::undo, enabled = controller.canUndo, showLabel = actionLabels)
            ResignButton(controller, showLabel = resignLabel)
            PgnButton(controller, onPastePgn, showLabel = actionLabels)
            Box(Modifier.padding(horizontal = 5.dp).size(1.dp, 22.dp).background(MaterialTheme.colorScheme.outlineVariant))
            NewGameAsker(controller) { onNewGame -> BarButton(AppIcons.New, "New Game", onNewGame, showLabel = newGameLabel, filled = true) }
        }
    }
}

/** The player's colour. A click swaps sides mid-game and turns the board; New game keeps the chosen colour. */
@Composable
private fun SideButton(controller: AppController) {
    val play = controller.settings.play
    val side = play.playerColor
    val tip = if (play.vsEngine) "Switch to ${side.opposite.displayName}" else "View from ${side.opposite.displayName}'s Side"
    Tip(tip) {
        BarItem(controller::swapSide) {
            SideTile(side, 28.dp)
            Text(side.displayName, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            Icon(AppIcons.SwapAcross, tip, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A colour's king on a grey square: the mark for the side you play. */
@Composable
internal fun SideTile(side: Color, size: Dp, modifier: Modifier = Modifier) {
    val pieces = rememberPieceSet()
    Box(modifier.size(size).background(Palette.sideTile, RoundedCornerShape(size * 0.22f)), contentAlignment = Alignment.Center) {
        Image(pieces.getValue(if (side == Color.WHITE) "wK" else "bK"), null, Modifier.size(size * 0.9f))
    }
}

/** The opponent, with its rating typed straight into the bar; a click elsewhere on it opens the choice. */
@Composable
private fun OpponentButton(controller: AppController) {
    val play = controller.settings.play
    var menu by remember { mutableStateOf(false) }
    BarItem({ menu = true }) {
        OpponentIcon(play.opponent, 28.dp)
        Text(
            play.opponent.displayName, Modifier.weight(1f, fill = false), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (play.vsEngine) CompositionLocalProvider(
            LocalContentColor provides MaterialTheme.colorScheme.primary,
            LocalTextStyle provides MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        ) {
            EloField(play.elo, play.opponent.eloRange, 13.sp) { elo ->
                val s = controller.settings
                controller.saveSettings(s.copy(play = s.play.withElo(elo)))
            }
        }
        Icon(AppIcons.Down, "Choose Opponent", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        for (opponent in Opponent.entries) DropdownMenuItem(
            leadingIcon = { OpponentIcon(opponent, 24.dp) },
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

@Composable
private fun ResignButton(controller: AppController, showLabel: Boolean) {
    var asking by remember { mutableStateOf(false) }
    Box {
        BarButton(AppIcons.Resign, "Resign", { asking = true }, enabled = controller.canResign, showLabel = showLabel)
        ResignPrompt(controller, asking, onDone = { asking = false })
    }
}

@Composable
private fun PgnButton(controller: AppController, onPastePgn: () -> Unit, showLabel: Boolean) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    Box {
        BarButton(AppIcons.Document, "PGN", { menu = true }, showLabel = showLabel, opensMenu = true)
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text("Copy PGN") }, enabled = controller.board.moves.isNotEmpty(),
                onClick = { menu = false; scope.launch { clipboard.setClipEntry(plainTextClip(controller.pgn())) } },
            )
            DropdownMenuItem(text = { Text("Paste PGN") }, onClick = { menu = false; onPastePgn() })
        }
    }
}

/** An action on a bar: an icon with its label, or the icon alone with the label as a tooltip. */
@Composable
internal fun BarButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showLabel: Boolean = false,
    /** The one button that stands out. */
    filled: Boolean = false,
    opensMenu: Boolean = false,
    iconSize: Dp = 17.dp,
) {
    val scheme = MaterialTheme.colorScheme
    val color = if (filled) scheme.onPrimaryContainer else scheme.onSurfaceVariant
    Tip(label.takeIf { !showLabel }) {
        BarItem(onClick, modifier, enabled, if (filled) scheme.primaryContainer else Paint.Transparent) {
            Icon(icon, label.takeIf { !showLabel }, Modifier.size(iconSize), tint = color)
            if (showLabel) Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1, softWrap = false)
            if (opensMenu) Icon(AppIcons.Down, null, Modifier.size(14.dp), tint = color)
        }
    }
}

@Composable
private fun BarItem(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    background: Paint = Paint.Transparent,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) = Row(
    modifier.alpha(if (enabled) 1f else 0.4f).height(36.dp).clip(itemShape).background(background)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 9.dp),
    horizontalArrangement = Arrangement.spacedBy(6.dp),
    verticalAlignment = Alignment.CenterVertically,
    content = content,
)

/** Shows [text] when the pointer rests on [content]; nothing extra when it's null. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Tip(text: String?, content: @Composable () -> Unit) {
    if (text == null) return content()
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(),
        tooltip = {
            PlainTooltip(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface) {
                Text(text, fontSize = 12.sp)
            }
        },
        state = rememberTooltipState(),
        focusable = false,
        content = content,
    )
}

private val fishPath = "M2.5 12C6 6.2 12 5.6 16 10L21.5 6C20.4 10 20.4 14 21.5 18L16 14C12 18.4 6 17.8 2.5 12Z"
private val mPath = "M5.5 18.5V6L12 14 18.5 6V18.5"

/** Each opponent's mark: a fish for Stockfish, a lavender M for Maia, a 2x2 checkerboard for free play. */
@Composable
internal fun OpponentIcon(opponent: Opponent, size: Dp, modifier: Modifier = Modifier) {
    val path = remember(opponent) {
        when (opponent) {
            Opponent.STOCKFISH -> PathParser().parsePathString(fishPath).toPath()
            Opponent.MAIA -> PathParser().parsePathString(mPath).toPath()
            Opponent.FREE_PLAY -> Path()
        }
    }
    Canvas(modifier.size(size).clip(RoundedCornerShape(size * 0.22f))) {
        when (opponent) {
            Opponent.STOCKFISH -> {
                drawRect(Palette.fishTile)
                // Drawn on a 24-unit grid, a little inside the tile.
                scale(this.size.width / 24f * 0.86f, pivot = Offset.Zero) {
                    translate(1.95f, 1.95f) {
                        drawPath(path, Palette.fish)
                        drawCircle(Palette.fishTile, 1.2f, Offset(7.3f, 11f))
                    }
                }
            }
            Opponent.MAIA -> {
                drawRect(Palette.maiaTile)
                scale(this.size.width / 24f, pivot = Offset.Zero) {
                    drawPath(path, Palette.maia, style = Stroke(3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            Opponent.FREE_PLAY -> {
                val half = Size(this.size.width / 2, this.size.height / 2)
                drawRect(Palette.lightSquare)
                drawRect(Palette.darkSquare, Offset(half.width, 0f), half)
                drawRect(Palette.darkSquare, Offset(0f, half.height), half)
            }
        }
    }
}
