package dev.chessfriend.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import dev.chessfriend.app.AppController
import dev.chessfriend.config.AppSettings
import dev.chessfriend.llm.ProviderKind
import dev.chessfriend.config.ReasoningSetting
import kotlin.math.roundToInt

/**
 * Settings, edited as a draft and saved on "Save". Only the things worth a
 * UI live here; everything else (thresholds, prompt text) is in files.
 */
@Composable
fun SettingsWindow(controller: AppController, onClose: () -> Unit) {
    DialogWindow(onCloseRequest = onClose, title = "Settings", state = rememberDialogState(width = 720.dp, height = 680.dp)) {
        SettingsContent(controller, onClose)
    }
}

/** The settings UI without its window, so it can also be rendered headlessly. */
@Composable
fun SettingsContent(controller: AppController, onClose: () -> Unit, initialTab: Int = 0) {
    var draft by remember { mutableStateOf(controller.settings) }
    var tab by remember { mutableIntStateOf(initialTab) }
    val tabs = listOf("Provider", "Coach", "Engine", "Play & board")

    ChessFriendTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column {
                TabRow(selectedTabIndex = tab) {
                    tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (tab) {
                        0 -> ProviderTab(controller, draft) { draft = it }
                        1 -> CoachTab(controller, draft) { draft = it }
                        2 -> EngineTab(controller, draft) { draft = it }
                        3 -> PlayTab(draft) { draft = it }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(shape = ButtonShape, onClick = { openFolder(controller.homeDir) }) { Text("Open config folder") }
                    Spacer(Modifier.weight(1f))
                    TextButton(shape = ButtonShape, onClick = onClose) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(shape = ButtonShape, onClick = { controller.saveSettings(draft); onClose() }) { Text("Save") }
                }
            }
        }
    }
}

@Composable
private fun ProviderTab(controller: AppController, s: AppSettings, set: (AppSettings) -> Unit) {
    val kind = s.provider.active
    val profile = s.provider.profile(kind)
    fun setProfile(p: dev.chessfriend.config.ProviderProfile) = set(s.copy(provider = s.provider.withProfile(kind, p)))

    Choice("Provider", kind, ProviderKind.entries, { it.displayName }) { set(s.copy(provider = s.provider.copy(active = it))) }
    Field("Base URL", profile.baseUrl) { setProfile(profile.copy(baseUrl = it)) }
    OutlinedTextField(
        value = profile.apiKey,
        onValueChange = { setProfile(profile.copy(apiKey = it)) },
        label = { Text("API key" + if (!kind.apiKeyRequired) " (optional)" else "") },
        visualTransformation = if (profile.apiKey.contains("\${")) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        supportingText = {
            Text(
                (if (controller.keysEncrypted) "Saved encrypted (Windows DPAPI). " else "Saved in settings.json. ") +
                    "Or write \${env:OPENROUTER_API_KEY} to read it from the environment.",
            )
        },
    )

    var models by remember(kind) { mutableStateOf<List<String>>(emptyList()) }
    var modelError by remember(kind) { mutableStateOf<String?>(null) }
    var loading by remember(kind) { mutableStateOf(false) }
    var filterOpen by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Field("Model", profile.model) { setProfile(profile.copy(model = it)); filterOpen = models.isNotEmpty() }
            val matches = models.filter { profile.model.isBlank() || it.contains(profile.model, ignoreCase = true) }.take(40)
            DropdownMenu(expanded = filterOpen && matches.isNotEmpty(), onDismissRequest = { filterOpen = false }, modifier = Modifier.heightIn(max = 360.dp)) {
                matches.forEach { m -> DropdownMenuItem(text = { Text(m, fontSize = 13.sp) }, onClick = { setProfile(profile.copy(model = m)); filterOpen = false }) }
            }
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(shape = ButtonShape, enabled = !loading, onClick = {
            loading = true
            modelError = null
            controller.listModels({ result ->
                loading = false
                result.onSuccess { models = it; filterOpen = true }.onFailure { modelError = it.message }
            }, s)
        }) { Text(if (loading) "Loading" else "Browse models") }
    }
    Hint(modelError ?: if (models.isNotEmpty()) "${models.size} models. Type in the field to filter." else "Type a model id (e.g. from openrouter.ai/models) or browse the provider's list.", isError = modelError != null)

    SectionTitle("Request options (left out unless switched on)")
    ToggleSlider("Temperature", s.generation.temperatureEnabled, s.generation.temperature.toFloat(), 0f..2f, "%.2f",
        onToggle = { set(s.copy(generation = s.generation.copy(temperatureEnabled = it))) },
        onValue = { set(s.copy(generation = s.generation.copy(temperature = (it * 100).roundToInt() / 100.0))) })
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(s.generation.maxTokensEnabled, { set(s.copy(generation = s.generation.copy(maxTokensEnabled = it))) })
        Spacer(Modifier.width(12.dp))
        NumberField("Max tokens", s.generation.maxTokens, enabled = s.generation.maxTokensEnabled) { set(s.copy(generation = s.generation.copy(maxTokens = it))) }
    }
    Choice("Reasoning effort", s.generation.reasoningEffort, ReasoningSetting.entries, { it.effort?.wire ?: "model default (not sent)" }) {
        set(s.copy(generation = s.generation.copy(reasoningEffort = it)))
    }
}

@Composable
private fun CoachTab(controller: AppController, s: AppSettings, set: (AppSettings) -> Unit) {
    val c = s.coach
    Choice("Persona (system prompt)", c.systemPrompt, controller.personas.ifEmpty { listOf(c.systemPrompt) }, { it }) { set(s.copy(coach = c.copy(systemPrompt = it))) }
    Row {
        TextButton(shape = ButtonShape, onClick = { openFolder(controller.promptsDir) }) { Text("Open prompts folder") }
    }
    Hint("Personas are the .md files in prompts/system; add a file to add a persona. The message templates are in prompts/.")
    Toggle("Auto-review my moves", c.autoReview) { set(s.copy(coach = c.copy(autoReview = it))) }
    Column {
        val d = c.reviewDelaySeconds
        Text("Wait before reviewing: ${if (d == 0.0) "none" else "%.1f s".format(java.util.Locale.ROOT, d)}", fontSize = 14.sp)
        Slider(
            value = d.toFloat().coerceIn(0f, 10f),
            onValueChange = { set(s.copy(coach = c.copy(reviewDelaySeconds = (it * 2).roundToInt() / 2.0))) },
            valueRange = 0f..10f,
        )
    }
    Hint("Counted from the opponent's reply. Moving again restarts the wait and interrupts a review in progress; the next review covers every move since the last one.")
    Toggle("Include engine lines in the brief", c.includeEngineLines) { set(s.copy(coach = c.copy(includeEngineLines = it))) }
    Toggle("Include ASCII boards in the brief", c.includeBoards) { set(s.copy(coach = c.copy(includeBoards = it))) }
    IntSlider("Previous positions shown", c.historyPositions, 0..8) { set(s.copy(coach = c.copy(historyPositions = it))) }
    IntSlider("Chat messages remembered", c.historyMessages, 0..30) { set(s.copy(coach = c.copy(historyMessages = it))) }
    Hint("Move classification thresholds (win% drop) are in settings.json under \"coach\".")
}

@Composable
private fun EngineTab(controller: AppController, s: AppSettings, set: (AppSettings) -> Unit) {
    val e = s.engine
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Field("Stockfish path", e.path) { set(s.copy(engine = e.copy(path = it))) } }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(shape = ButtonShape, onClick = {
            val dialog = java.awt.FileDialog(null as java.awt.Frame?, "Choose Stockfish", java.awt.FileDialog.LOAD)
            dialog.isVisible = true
            if (dialog.file != null) set(s.copy(engine = e.copy(path = java.io.File(dialog.directory, dialog.file).absolutePath)))
        }) { Text("Browse") }
    }
    Hint("Leave blank to use stockfish*.exe from ${controller.enginesDir} or PATH.")
    IntSlider("Search depth", e.depth, 6..30) { set(s.copy(engine = e.copy(depth = it))) }
    IntSlider("Lines (MultiPV)", e.multiPv, 1..5) { set(s.copy(engine = e.copy(multiPv = it))) }
    IntSlider("Threads", e.threads, 1..(Runtime.getRuntime().availableProcessors().coerceAtLeast(1))) { set(s.copy(engine = e.copy(threads = it))) }
    NumberField("Hash (MB)", e.hashMb) { set(s.copy(engine = e.copy(hashMb = it))) }
}

@Composable
private fun PlayTab(s: AppSettings, set: (AppSettings) -> Unit) {
    val p = s.play
    val b = s.board
    Toggle("Play against Stockfish", p.vsEngine) { set(s.copy(play = p.copy(vsEngine = it))) }
    IntSlider("Opponent strength (Elo)", p.engineElo, dev.chessfriend.config.PlaySettings.ELO_RANGE, step = 10) { set(s.copy(play = p.copy(engineElo = it))) }
    Hint("Stockfish's limited-strength mode goes down to 1320.")
    IntSlider("Opponent think time (ms)", p.engineMovetimeMs.toInt(), 100..5000, step = 100) { set(s.copy(play = p.copy(engineMovetimeMs = it.toLong()))) }
    SectionTitle("Board")
    Toggle("Coordinates", b.showCoordinates) { set(s.copy(board = b.copy(showCoordinates = it))) }
    Toggle("Show legal moves", b.showLegalMoves) { set(s.copy(board = b.copy(showLegalMoves = it))) }
    Toggle("Eval bar", b.showEvalBar) { set(s.copy(board = b.copy(showEvalBar = it))) }
}

// small controls

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())

@Composable
private fun NumberField(label: String, value: Int, enabled: Boolean = true, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        text, { t -> text = t.filter(Char::isDigit); text.toIntOrNull()?.let(onChange) },
        label = { Text(label) }, singleLine = true, enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.width(200.dp),
    )
}

@Composable
private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(value, onChange)
        Spacer(Modifier.width(12.dp))
        Text(label)
    }
}

@Composable
private fun IntSlider(label: String, value: Int, range: IntRange, step: Int = 1, onChange: (Int) -> Unit) {
    Column {
        Text("$label: $value", fontSize = 14.sp)
        Slider(
            value = value.toFloat().coerceIn(range.first.toFloat(), range.last.toFloat()),
            onValueChange = { onChange(((it / step).roundToInt() * step).coerceIn(range)) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
        )
    }
}

@Composable
private fun ToggleSlider(
    label: String, enabled: Boolean, value: Float, range: ClosedFloatingPointRange<Float>, format: String,
    onToggle: (Boolean) -> Unit, onValue: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(enabled, onToggle)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("$label: ${if (enabled) format.format(value) else "model default (not sent)"}", fontSize = 14.sp)
            Slider(value, onValue, enabled = enabled, valueRange = range)
        }
    }
}

@Composable
private fun <T> Choice(label: String, value: T, options: List<T>, name: (T) -> String, onChange: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(shape = ButtonShape, onClick = { open = true }) { Text(name(value)) }
            DropdownMenu(open, { open = false }) {
                options.forEach { o -> DropdownMenuItem(text = { Text(name(o)) }, onClick = { open = false; onChange(o) }) }
            }
        }
    }
}

@Composable
private fun Hint(text: String, isError: Boolean = false) =
    Text(text, fontSize = 12.sp, color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)

