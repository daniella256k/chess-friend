package dev.chessfriend.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chessfriend.app.AppController
import dev.chessfriend.core.Color
import dev.chessfriend.core.Game
import dev.chessfriend.core.Openings
import dev.chessfriend.core.Pgn
import dev.chessfriend.core.PgnResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Paste PGN as a small window of its own, for the wide layout. */
@Composable
fun PastePgnDialog(controller: AppController, onClose: () -> Unit) {
    PlatformDialog(title = "Paste PGN", width = 480.dp, height = 425.dp, onClose = onClose) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            PastePgnForm(controller, onClose, Modifier.padding(18.dp), focusField = true)
        }
    }
}

/** Paste PGN inside the app, for phones: a card at the top, clear of the keyboard. */
@Composable
fun PastePgnOverlay(controller: AppController, onClose: () -> Unit, initialText: String = "") {
    PlatformBackHandler(onBack = onClose)
    Scrim(onDismiss = onClose) {
        Surface(
            Modifier.align(Alignment.TopCenter).padding(14.dp).widthIn(max = 480.dp).fillMaxWidth()
                // Taps on the card itself must not reach the backdrop, which closes it.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.padding(18.dp)) {
                Text("Paste PGN", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                PastePgnForm(controller, onClose, initialText = initialText)
            }
        }
    }
}

private val FormGap = 12.dp
private val StatusHeight = 18.dp
private val NoteHeight = 16.dp

/** A readable PGN and what to say about it. */
private class Preview(val game: Game, val opening: String?, val summary: String)

/** The popup's content, without its window so it can also be rendered headlessly. */
@Composable
fun PastePgnForm(
    controller: AppController,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    initialText: String = "",
    /** Put the cursor in the field at once. Not on phones, where the keyboard would pop up. */
    focusField: Boolean = false,
) {
    var text by remember { mutableStateOf(initialText) }
    var preview by remember { mutableStateOf<Preview?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    // The side picked by hand; null follows the pasted game.
    var picked by remember { mutableStateOf<Color?>(null) }
    val play = controller.settings.play
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val focus = remember { FocusRequester() }
    fun change(new: String) {
        if (new == text) return
        text = new
        // Never offer to load a game that no longer matches the text.
        preview = null
        problem = null
    }

    if (focusField) LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(text) {
        if (text.isBlank()) return@LaunchedEffect
        when (val result = withContext(Dispatchers.Default) { Pgn.parse(text) }) {
            is PgnResult.Problem -> problem = result.message
            is PgnResult.Loaded -> preview = withContext(Dispatchers.Default) { describe(result.game) }
        }
    }

    // Against the computer, start on the side to move: otherwise it would reply the moment the game loads.
    val playOn = play.vsEngine && preview?.game?.status?.isOver != true
    val side = picked ?: preview?.game?.sideToMove?.takeIf { playOn } ?: play.playerColor

    val replaces = controller.board.moves.isNotEmpty() || controller.coachEntries.isNotEmpty()
    // The box takes the room of any line that isn't showing, so there are no gaps and the buttons stay put.
    val fieldHeight = 160.dp + (if (text.isBlank()) StatusHeight + FormGap else 0.dp) + (if (replaces) 0.dp else NoteHeight + FormGap)

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(FormGap)) {
        OutlinedTextField(
            value = text,
            onValueChange = ::change,
            modifier = Modifier.fillMaxWidth().height(fieldHeight).focusRequester(focus),
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp),
            placeholder = { Text("1. e4 e5 2. Nf3 Nc6", fontFamily = FontFamily.Monospace, fontSize = 13.sp) },
            isError = problem != null,
        )
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        if (text.isNotBlank()) Row(Modifier.fillMaxWidth().heightIn(min = StatusHeight)) {
            val p = preview
            val error = problem
            when {
                error != null -> Text(error, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.error)
                p != null -> {
                    Text(
                        p.opening ?: "Ready to load", Modifier.weight(1f), fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(p.summary, fontSize = 13.sp, lineHeight = 18.sp, color = muted)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (playOn) "Play on as" else "View as", Modifier.weight(1f), fontSize = 14.sp)
            for (c in Color.entries) {
                Spacer(Modifier.width(6.dp))
                RowButton(c.displayName, { picked = c }, style = if (c == side) RowButtonStyle.Tonal else RowButtonStyle.Outlined)
            }
        }
        if (replaces) {
            Text("Replaces the current game and chat.", Modifier.height(NoteHeight), fontSize = 12.sp, lineHeight = 16.sp, color = muted)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ShrinkRow(Modifier.weight(1f)) {
                RowButton("Paste", { scope.launch { clipboard.getClipEntry()?.plainText()?.let(::change) } }, style = RowButtonStyle.Text)
                RowButton("Cancel", onClose, style = RowButtonStyle.Text)
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { preview?.let { controller.loadGame(it.game, side); onClose() } },
                enabled = preview != null,
                shape = ButtonShape,
                modifier = Modifier.heightIn(min = 40.dp),
            ) { Text("Load Game", fontSize = 13.sp, maxLines = 1, softWrap = false) }
        }
    }
}

private fun describe(game: Game): Preview {
    val count = game.moves.distinctBy { it.moveNumber }.size
    val moves = if (count == 1) "1 move" else "$count moves"
    val state = if (game.status.isOver) game.status.describe() else "${game.sideToMove.displayName} to move"
    return Preview(game, Openings.classify(game)?.opening?.family, "$moves, $state")
}
