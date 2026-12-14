package dev.chessfriend.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mikepenz.markdown.m3.Markdown
import dev.chessfriend.app.AppController
import dev.chessfriend.app.CoachEntry
import dev.chessfriend.app.EntryKind

@Composable
fun CoachPanel(
    controller: AppController,
    onOpenSettings: () -> Unit,
    onManageCoaches: () -> Unit,
    modifier: Modifier = Modifier,
    /** On phones, where the panel is a sheet: a handle on top that closes it on tap or a swipe down. */
    onCollapse: (() -> Unit)? = null,
    /** Lets the handle drag the sheet; without it a swipe down just calls [onCollapse]. */
    collapseDrag: Modifier? = null,
) {
    Column(modifier) {
        onCollapse?.let { Handle(Modifier.clickable(onClick = it).then(collapseDrag ?: Modifier.swipe(onDown = it))) }
        CoachHeader(controller, onOpenSettings, onManageCoaches)
        Spacer(Modifier.height(8.dp))

        val entries = controller.coachEntries
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (entries.isEmpty() && !controller.offersReview) EmptyCoach(controller)
            else ChatList(controller, onRetry = controller::retry.takeIf { !controller.coachBusy })
        }
        Spacer(Modifier.height(8.dp))
        QuestionInput(onSend = controller::ask, onStop = controller::stopCoach.takeIf { controller.coachBusy }, menu = { CoachMenu(controller) })
    }
}

/** What the coach can be asked for at a click, behind the dots in the chat box. */
@Composable
private fun CoachMenu(controller: AppController) {
    var open by remember { mutableStateOf(false) }
    Box {
        BarButton(AppIcons.More, "Reviews", { open = true }, iconSize = 20.dp)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) { ReviewMenuItems(controller, onPick = { open = false }) }
    }
}

/** The coach's ready-made requests, for the chat box's menu and the phone's More menu. */
@Composable
internal fun ReviewMenuItems(
    controller: AppController,
    /** Runs before each, to close the menu they're in. */
    onPick: () -> Unit,
    /** Runs after the ones answered in the chat. */
    onAsked: () -> Unit = {},
) {
    @Composable
    fun Item(icon: ImageVector, text: String, enabled: Boolean, onClick: () -> Unit) = DropdownMenuItem(
        text = { Text(text) }, enabled = enabled, onClick = { onPick(); onClick() },
        leadingIcon = { Icon(icon, null, Modifier.size(19.dp)) },
    )
    val free = !controller.coachBusy
    // A review already written, or on its way, only needs opening.
    Item(AppIcons.ReviewGame, "Review Game", controller.canReviewGame && (free || controller.currentReview != null), controller::reviewGame)
    Item(AppIcons.Review, "Review Last Move", controller.canReview && free) { controller.reviewLastMove(); onAsked() }
    Item(AppIcons.Assess, "Assess Position", free) { controller.reviewPosition(); onAsked() }
}

/**
 * The chat. A plain scrolling column (not lazy): pixel-smooth wheel
 * scrolling, and card heights never get re-guessed mid-scroll.
 *
 * It follows new text only while you're at the bottom; scroll up and it
 * stays put, with a button to jump back down. Only the latest turn is open:
 * older cards collapse to one line and open on click.
 */
@Composable
private fun ChatList(controller: AppController, onRetry: ((Long) -> Unit)?) {
    val entries = controller.coachEntries
    val scroll = rememberScrollState()
    var follow by remember { mutableStateOf(true) }
    val opened = remember { mutableStateMapOf<Long, Boolean>() }

    // The latest turn: the last card, plus the question it answers.
    val latestStart = when {
        entries.size >= 2 && entries.last().kind == EntryKind.ANSWER && entries[entries.lastIndex - 1].kind == EntryKind.QUESTION -> entries.lastIndex - 1
        else -> entries.lastIndex
    }

    // Scrolling up stops following; reaching the bottom again resumes it.
    LaunchedEffect(scroll) {
        var last = scroll.value
        snapshotFlow { scroll.value }.collect { v ->
            if (v < last) follow = false
            if (v >= scroll.maxValue - 32) follow = true
            last = v
        }
    }
    // Content grew (streaming text, new card): stay pinned to the bottom when following.
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.maxValue }.collect { max -> if (follow) scroll.scrollTo(max) }
    }
    // A new card always brings you to it.
    LaunchedEffect(entries.size) {
        follow = true
        scroll.scrollTo(scroll.maxValue)
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            entries.forEachIndexed { index, entry ->
                key(entry.id) {
                    val open = opened[entry.id] ?: (index >= latestStart || entry.streaming)
                    // Only the newest reply can be retried: older ones were about an earlier moment of the game.
                    val retry = onRetry?.takeIf { index == entries.lastIndex && entry.retryable }?.let { r -> { r(entry.id) } }
                    val openReview = { controller.openReview(entry.id) }.takeIf { entry.kind == EntryKind.GAME_REVIEW }
                    if (open) EntryCard(entry, onCollapse = if (index < latestStart) ({ opened[entry.id] = false }) else null, onRetry = retry, onOpenReview = openReview)
                    else CollapsedCard(entry) { opened[entry.id] = true }
                }
            }
            if (controller.offersReview) GameOverCard(controller)
        }
        VerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        if (!follow) {
            val scope = rememberCoroutineScope()
            SmallFloatingActionButton(
                onClick = { follow = true; scope.launch { scroll.animateScrollTo(scroll.maxValue) } },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
            ) { Text("Jump to Latest", Modifier.padding(horizontal = 12.dp), fontSize = 12.sp) }
        }
    }
}

@Composable
private fun CoachHeader(controller: AppController, onOpenSettings: () -> Unit, onManageCoaches: () -> Unit) {
    // Settings never moves: everything else shares what's left and truncates.
    // Two rows: the title over the auto-review checkbox, the persona over the model.
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        Column {
            Text("Coach", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            AutoReviewCheckbox(controller)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceAround) {
            PersonaPicker(controller, onManageCoaches)
            val model = controller.settings.activeProfile.model.ifBlank { "no model selected" }
            Text(
                "${controller.settings.provider.active.displayName}: $model",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        ClearChatButton(controller)
        BarButton(AppIcons.Settings, "Settings", onOpenSettings, iconSize = 20.dp)
    }
}

@Composable
private fun ClearChatButton(controller: AppController) {
    var asking by remember { mutableStateOf(false) }
    Box {
        BarButton(AppIcons.Clear, "Clear Chat", { asking = true }, enabled = controller.coachEntries.isNotEmpty(), iconSize = 19.dp)
        ClearChatPrompt(controller, asking, onDone = { asking = false })
    }
}

/** Asks before clearing the chat, as it can't be undone. */
@Composable
internal fun ClearChatPrompt(controller: AppController, open: Boolean, onDone: () -> Unit) =
    ConfirmPrompt("Clear the chat?", "This can't be undone.", "Clear", open, onDone, controller::clearChat)

/** Gives [button] its click: a new game at once, or a question first when the current game or chat would be lost. */
@Composable
internal fun NewGameAsker(controller: AppController, modifier: Modifier = Modifier, button: @Composable (onClick: () -> Unit) -> Unit) {
    var asking by remember { mutableStateOf(false) }
    Box(modifier) {
        button { if (controller.newGameLosesWork) asking = true else controller.newGame() }
        ConfirmPrompt("Start a new game?", "The current game and chat will be lost.", "New Game", asking, { asking = false }, controller::newGame)
    }
}

/** Asks before resigning. */
@Composable
internal fun ResignPrompt(controller: AppController, open: Boolean, onDone: () -> Unit) =
    ConfirmPrompt("Resign this game?", "${controller.settings.play.opponent.displayName} wins. Undo takes it back.", "Resign", open, onDone, controller::resign)

/** A small question next to the button that raised it. */
@Composable
internal fun ConfirmPrompt(title: String, detail: String, action: String, open: Boolean, onDone: () -> Unit, onConfirm: () -> Unit) {
    DropdownMenu(expanded = open, onDismissRequest = onDone) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RowButton("Cancel", onDone, style = RowButtonStyle.Text)
                RowButton(action, { onDone(); onConfirm() }, style = RowButtonStyle.Tonal)
            }
        }
    }
}

/** Same setting as the switch in Settings, Coach tab. Off: only the buttons ask the coach. */
@Composable
private fun AutoReviewCheckbox(controller: AppController) {
    val on = controller.settings.coach.autoReview
    Row(
        Modifier.clip(RoundedCornerShape(4.dp)).clickable { controller.setAutoReview(!on) }.padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
            Checkbox(on, onCheckedChange = controller::setAutoReview, Modifier.size(14.dp).scale(0.75f))
        }
        Spacer(Modifier.width(6.dp))
        Text("Auto-review", fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PersonaPicker(controller: AppController, onManageCoaches: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        // A plain label, not a TextButton: no extra padding, so it lines up with the model line below.
        Text(
            "Persona: ${controller.settings.coach.systemPrompt} \u25BE",
            Modifier.clip(RoundedCornerShape(4.dp)).clickable { controller.reloadPrompts(); open = true }.padding(vertical = 2.dp),
            fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        val scheme = MaterialTheme.colorScheme
        val scroll = rememberScrollState()
        var footerHeight by remember { mutableIntStateOf(0) }
        DropdownMenu(
            expanded = open, onDismissRequest = { open = false }, scrollState = scroll,
            // The footer's shade is drawn on the menu itself, to reach its edge past the menu's own padding.
            // In a list too long to fit, it scrolls along with the footer.
            modifier = Modifier.drawBehind {
                val top = size.height - MenuPadding.toPx() - footerHeight + (scroll.maxValue - scroll.value)
                if (top < size.height) drawRect(scheme.surfaceContainerHighest, Offset(0f, top), Size(size.width, size.height - top))
            },
        ) {
            controller.personas.forEach { name ->
                val inUse = name == controller.settings.coach.systemPrompt
                DropdownMenuItem(
                    text = { Text(name, color = if (inUse) scheme.primary else scheme.onSurface, fontWeight = if (inUse) FontWeight.SemiBold else null) },
                    onClick = { open = false; controller.selectPersona(name) },
                )
            }
            Spacer(Modifier.height(MenuPadding))
            Column(Modifier.fillMaxWidth().onSizeChanged { footerHeight = it.height }.padding(top = MenuPadding)) {
                MenuAction(AppIcons.Edit, "Manage Coaches") { open = false; onManageCoaches() }
                openFolder?.let { openDir ->
                    MenuAction(AppIcons.Folder, "Open Prompts Folder") { open = false; openDir(controller.promptsDir) }
                }
            }
        }
    }
}

/** The space Material leaves above and below a menu's items. */
private val MenuPadding = 8.dp

/** Something the coach menu does, set apart from the coaches it lists. */
@Composable
private fun MenuAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.primary
    DropdownMenuItem(
        text = { Text(label, color = color, fontWeight = FontWeight.SemiBold, maxLines = 1) },
        leadingIcon = { Icon(icon, null, Modifier.size(19.dp), tint = color) },
        onClick = onClick,
    )
}

@Composable
private fun EmptyCoach(controller: AppController) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Make a move and I'll talk you through it.", fontSize = 16.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            if (controller.settings.coach.autoReview) "Each of your moves gets reviewed automatically." else "Auto-review is off: use the menu in the box below.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp,
        )
        controller.configProblem()?.let {
            Spacer(Modifier.height(16.dp))
            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        }
    }
}

private val cardShape = RoundedCornerShape(10.dp)

@Composable
private fun cardColor(entry: CoachEntry) =
    if (entry.kind == EntryKind.QUESTION) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer

/** What the chat shows of an entry: of a game review only the story, as the rest belongs with the board. */
internal fun chatText(entry: CoachEntry): String = if (entry.kind == EntryKind.GAME_REVIEW) reviewText(entry)?.story.orEmpty() else entry.text

/** A one-line stand-in for an older message: title, verdict and the start of the text. */
@Composable
private fun CollapsedCard(entry: CoachEntry, onOpen: () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    // A long title may take at most 60% of the line, so the preview and "Show" always keep room.
    val titleMax = maxWidth * 0.6f
    Row(
        Modifier.fillMaxWidth()
            .clip(cardShape)
            .background(cardColor(entry))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, cardShape)
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            entry.title, Modifier.widthIn(max = titleMax),
            fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        entry.classification?.let { Spacer(Modifier.width(6.dp)); ClassChip(it) }
        Spacer(Modifier.width(8.dp))
        val preview = entry.error ?: chatText(entry).lineSequence().map { it.trim().trim('*', '#', '-', ' ') }.firstOrNull { it.isNotEmpty() }.orEmpty()
        Text(
            preview, Modifier.weight(1f),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(8.dp))
        Text("Show", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
    }
}

@Composable
internal fun ClassChip(c: dev.chessfriend.analysis.MoveClass) {
    Text(
        c.label + (if (c.symbol.isNotEmpty()) " ${c.symbol}" else ""),
        Modifier.background(Palette.forClass(c).copy(alpha = 0.18f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
        color = Palette.forClass(c), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1,
    )
}

@Composable
internal fun EntryCard(entry: CoachEntry, onCollapse: (() -> Unit)?, onRetry: (() -> Unit)? = null, onOpenReview: (() -> Unit)? = null) {
    val text = chatText(entry)
    val isUser = entry.kind == EntryKind.QUESTION
    Column(
        Modifier.fillMaxWidth()
            .background(cardColor(entry), cardShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, cardShape)
            .padding(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Title and chip take all the free space, so the spinner and "Hide" stay at the right edge.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    entry.title, Modifier.weight(1f, fill = false),
                    fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                entry.classification?.let { Spacer(Modifier.width(8.dp)); ClassChip(it) }
            }
            if (entry.streaming) {
                Spacer(Modifier.width(8.dp))
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            }
            onCollapse?.let {
                Spacer(Modifier.width(8.dp))
                Text("Hide", Modifier.clickable(onClick = it), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(6.dp))

        entry.prompt?.let { Collapsible("Coach View", it, startOpen = false, mono = true) }
        if (entry.reasoning.isNotEmpty()) Collapsible("Thinking", entry.reasoning, startOpen = false, mono = false)

        if (isUser) {
            SelectionContainer { Text(text) }
        } else if (text.isNotEmpty()) {
            SelectionContainer { Markdown(content = text) }
        } else if (entry.streaming && entry.error == null) {
            // Styled apart from the grey "Show …" toggles above so the live status stands out.
            Text(
                (entry.status ?: "Thinking") + "…",
                Modifier.padding(top = 4.dp),
                color = MaterialTheme.colorScheme.primary, fontSize = 13.sp,
                fontStyle = FontStyle.Italic, fontWeight = FontWeight.Medium,
            )
        }

        entry.notices.forEach { Text(it, fontSize = 12.sp, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        entry.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        onOpenReview?.let {
            Spacer(Modifier.height(8.dp))
            RowButton("Open Review", it, style = RowButtonStyle.Tonal, leading = { Icon(AppIcons.ReviewGame, null, Modifier.size(16.dp)) })
        }
        onRetry?.let {
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = it, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) { Text("Retry", fontSize = 13.sp) }
        }
    }
}

@Composable
private fun Collapsible(label: String, body: String, startOpen: Boolean, mono: Boolean) {
    var open by remember { mutableStateOf(startOpen) }
    Text(
        (if (open) "▾ Hide " else "▸ Show ") + label,
        Modifier.clickable { open = !open }.padding(vertical = 4.dp),
        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (open) {
        SelectionContainer {
            Text(
                body,
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background, RoundedCornerShape(6.dp)).padding(8.dp),
                fontSize = 11.sp,
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The box to write to the coach in: a [menu] of ready-made requests, if any, the text and the send button. */
@Composable
internal fun QuestionInput(
    onSend: (String) -> Unit,
    /** Set while the coach is answering: the send button then stops it. */
    onStop: (() -> Unit)? = null,
    menu: (@Composable () -> Unit)? = null,
    hint: String = "Ask the coach anything",
) {
    var text by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    fun send() { if (text.isNotBlank()) { onSend(text); text = "" } }
    val button: @Composable () -> Unit = {
        if (onStop != null) BarButton(AppIcons.Stop, "Stop", onStop, showLabel = true, filled = true, iconSize = 15.dp)
        else SendButton(enabled = text.isNotBlank(), onClick = ::send)
    }
    Column(
        Modifier.fillMaxWidth()
            .background(scheme.surfaceContainer, inputShape)
            .border(1.dp, if (focused) scheme.primary.copy(alpha = 0.6f) else scheme.outlineVariant, inputShape)
            .padding(6.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            menu?.let { Box(Modifier.padding(bottom = 3.dp)) { it() } }
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface, fontSize = 15.sp),
                cursorBrush = SolidColor(scheme.primary),
                modifier = Modifier.weight(1f).heightIn(min = 42.dp, max = 160.dp)
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter) && !e.isShiftPressed) { send(); true } else false
                    },
                decorationBox = { field ->
                    Box(Modifier.padding(horizontal = 8.dp, vertical = 9.dp)) {
                        if (text.isEmpty()) Text(hint, color = scheme.onSurfaceVariant, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        field()
                    }
                },
            )
            Box(Modifier.padding(start = 6.dp, bottom = 3.dp)) { button() }
        }
    }
}

private val inputShape = RoundedCornerShape(12.dp)

/** Greyed until there's something to send, then gold. */
@Composable
private fun SendButton(enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Tip("Send") {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(8.dp))
                .background(if (enabled) scheme.primary else scheme.surfaceContainerHighest)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(AppIcons.Send, "Send", Modifier.size(18.dp), tint = if (enabled) scheme.onPrimary else scheme.onSurfaceVariant.copy(alpha = 0.6f)) }
    }
}
