package dev.chessfriend.app.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chessfriend.app.AppController
import dev.chessfriend.config.CoachFile

/** A coach being written. [original] is the coach it's saved over; null for a new one. */
class CoachDraft(val original: String?, val builtIn: Boolean, private val startName: String, private val startText: String) {
    var name by mutableStateOf(startName)
    var text by mutableStateOf(startText)
    val changed get() = name != startName || text != startText
}

/**
 * The coach list and editor: what's open and what's typed. Kept outside the
 * layouts, so switching between the phone and wide layout loses nothing.
 */
class CoachManager(private val controller: AppController) {
    var isOpen by mutableStateOf(false)
        private set
    /** The coach in the editor; null while the list shows. */
    var draft by mutableStateOf<CoachDraft?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    /** Set while asking whether to drop what was typed: what to do once it may go. */
    var leaving by mutableStateOf<(() -> Unit)?>(null)
        private set

    val title get() = draft.let { if (it == null) "Coaches" else if (it.original == null) "New coach" else "Edit coach" }

    fun open() {
        controller.reloadPrompts()
        show(null)
        isOpen = true
    }

    /** From the editor to the list, from the list out. Asks first when something typed would be lost. */
    fun back() = if (draft != null) leave { show(null) } else isOpen = false

    /** Closes the whole window. */
    fun close() = leave { show(null); isOpen = false }

    private fun leave(then: () -> Unit) {
        if (draft?.changed == true) leaving = then else then()
    }

    fun stay() { leaving = null }

    fun create() = show(CoachDraft(null, builtIn = false, "", controller.newCoachText))

    fun edit(coach: CoachFile) = read(coach) { CoachDraft(coach.name, coach.builtIn, coach.name, it) }

    fun copy(coach: CoachFile) = read(coach) { text ->
        val taken = controller.personas.map { it.lowercase() }
        val name = generateSequence(1) { it + 1 }.map { "${coach.name} copy" + if (it == 1) "" else " $it" }.first { it.lowercase() !in taken }
        CoachDraft(null, builtIn = false, name, text)
    }

    private fun read(coach: CoachFile, draft: (String) -> CoachDraft) {
        val text = controller.coachText(coach.name)
        if (text != null) return show(draft(text))
        controller.reloadPrompts()
        problem = "Couldn't read ${coach.name}."
    }

    fun save() {
        val d = draft ?: return
        // A space left by the keyboard's autocomplete is no reason to complain.
        val name = if (d.name == d.original) d.name else d.name.trim()
        val wrong = if (d.original == null || d.changed) controller.saveCoach(d.original, name, d.text) else null
        if (wrong == null) show(null) else problem = wrong
    }

    fun delete(name: String) { problem = controller.deleteCoach(name) }

    fun reset(name: String) {
        val wrong = controller.resetCoach(name)
        if (wrong == null) show(null) else problem = wrong
    }

    fun edited() { problem = null }

    private fun show(next: CoachDraft?) {
        draft = next
        problem = null
        leaving = null
    }
}

/** The coaches in a window of their own, for the wide layout. */
@Composable
fun CoachManagerWindow(controller: AppController, manager: CoachManager) {
    PlatformDialog(title = manager.title, width = 560.dp, height = 600.dp, onClose = manager::close) {
        ChessFriendTheme {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                CoachManagerContent(controller, manager, Modifier.padding(18.dp))
            }
        }
    }
}

/** The coaches as a full-screen page with a back button, for phones. */
@Composable
fun CoachManagerPage(controller: AppController, manager: CoachManager) {
    PlatformBackHandler(onBack = manager::back)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(manager::back, Modifier.size(48.dp)) { Icon(AppIcons.Back, "Back") }
                Text(manager.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            CoachManagerContent(controller, manager, Modifier.weight(1f).padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
        }
    }
}

@Composable
private fun CoachManagerContent(controller: AppController, manager: CoachManager, modifier: Modifier) {
    val draft = manager.draft
    if (draft == null) CoachList(controller, manager, modifier) else CoachEditor(controller, manager, draft, modifier)
}

@Composable
private fun CoachList(controller: AppController, manager: CoachManager, modifier: Modifier) {
    val (builtIn, custom) = controller.coaches.partition { it.builtIn }
    Column(modifier.fillMaxSize()) {
        val scroll = rememberScrollState()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Hint("Choose a coach to edit it. A coach's instructions set how it talks and what it looks for.")
                if (custom.isNotEmpty()) Column {
                    SectionTitle("Your coaches")
                    custom.forEach { CoachRow(controller, manager, it) }
                }
                Column {
                    SectionTitle("Built in")
                    builtIn.forEach { CoachRow(controller, manager, it) }
                }
            }
            VerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
        Problem(manager)
        Spacer(Modifier.height(12.dp))
        Button(manager::create, Modifier.align(Alignment.End).heightIn(min = 44.dp), shape = ButtonShape) {
            Icon(AppIcons.New, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("New Coach", maxLines = 1)
        }
    }
}

@Composable
private fun CoachRow(controller: AppController, manager: CoachManager, coach: CoachFile) {
    val notes = listOfNotNull("In use".takeIf { coach.name == controller.settings.coach.systemPrompt }, "Edited".takeIf { coach.edited })
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClickLabel = "Edit") { manager.edit(coach) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(coach.name, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (notes.isNotEmpty()) Hint(notes.joinToString(", "))
        }
        BarButton(AppIcons.Copy, "Copy ${coach.name}", { manager.copy(coach) }, iconSize = 20.dp)
        if (coach.edited) ResetAsker(manager, coach.name) { BarButton(AppIcons.Undo, "Reset ${coach.name}", it, iconSize = 20.dp) }
        if (!coach.builtIn) {
            var asking by remember(coach.name) { mutableStateOf(false) }
            Box {
                BarButton(AppIcons.Clear, "Delete ${coach.name}", { asking = true }, iconSize = 20.dp)
                ConfirmPrompt("Delete ${coach.name}?", "This can't be undone.", "Delete", asking, { asking = false }) { manager.delete(coach.name) }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

/** Asks before a built-in coach goes back to its original text. */
@Composable
private fun ResetAsker(manager: CoachManager, name: String, button: @Composable (onClick: () -> Unit) -> Unit) {
    var asking by remember(name) { mutableStateOf(false) }
    Box {
        button { asking = true }
        ConfirmPrompt("Reset $name?", "Your changes to it will be lost.", "Reset", asking, { asking = false }) { manager.reset(name) }
    }
}

@Composable
private fun CoachEditor(controller: AppController, manager: CoachManager, draft: CoachDraft, modifier: Modifier) {
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            draft.name, { draft.name = it; manager.edited() }, Modifier.fillMaxWidth(),
            label = { Text("Name") }, singleLine = true, textStyle = FieldStyle, enabled = !draft.builtIn,
        )
        if (draft.builtIn) Hint("Built-in coaches keep their names. Copy one to make your own version.")
        OutlinedTextField(
            draft.text, { draft.text = it; manager.edited() }, Modifier.fillMaxWidth().weight(1f),
            label = { Text("Instructions") }, textStyle = FieldStyle.copy(lineHeight = 20.sp),
        )
        Problem(manager)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val name = draft.original
            if (name != null && controller.coaches.any { it.name == name && it.edited }) {
                ResetAsker(manager, name) { RowButton("Reset to Default", it, style = RowButtonStyle.Text) }
            }
            Spacer(Modifier.weight(1f))
            Box {
                RowButton("Cancel", manager::back, style = RowButtonStyle.Text)
                // Also raised by the back gesture and the window's close button.
                val leaving = manager.leaving
                ConfirmPrompt("Discard changes?", "What you typed will be lost.", "Discard", leaving != null, manager::stay) { leaving?.invoke() }
            }
            Spacer(Modifier.width(8.dp))
            Button(manager::save, Modifier.heightIn(min = 40.dp), shape = ButtonShape) { Text("Save", maxLines = 1) }
        }
    }
}

@Composable
private fun Problem(manager: CoachManager) {
    manager.problem?.let { Text(it, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.error) }
}
