package dev.chessfriend.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.font.FontWeight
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.ScrollableTabRow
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
import dev.chessfriend.app.AppController
import dev.chessfriend.config.AppSettings
import dev.chessfriend.config.Opponent
import dev.chessfriend.llm.ProviderKind
import dev.chessfriend.config.ReasoningSetting
import kotlin.math.roundToInt

/**
 * Settings, edited as a draft and saved on "Save". Only the things worth a
 * UI live here; everything else (thresholds, prompt text) is in files.
 */
@Composable
fun SettingsWindow(controller: AppController, onClose: () -> Unit) {
    PlatformDialog(title = "Settings", width = 720.dp, height = 680.dp, onClose = onClose) {
        SettingsContent(controller, onClose)
    }
}

/** Settings as a full-screen page with a back button, for phones. */
@Composable
fun SettingsPage(controller: AppController, onClose: () -> Unit, initialTab: Int = 0) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose, Modifier.size(48.dp)) { Icon(AppIcons.Back, "Back") }
                Text("Settings", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            Box(Modifier.weight(1f)) { SettingsContent(controller, onClose, initialTab) }
        }
    }
}

/** The settings UI without its window, so it can also be rendered headlessly. */
@Composable
fun SettingsContent(controller: AppController, onClose: () -> Unit, initialTab: Int = 0) {
    var draft by remember { mutableStateOf(controller.settings) }
    var tab by remember { mutableIntStateOf(initialTab) }
    val tabs = listOf("Provider", "Coach", "Engine", "Play & board", "About")

    ChessFriendTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column {
                BoxWithConstraints {
                    val tabItems: @Composable () -> Unit = {
                        tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, maxLines = 1) }) }
                    }
                    // Five tabs don't fit across a phone: there the row scrolls sideways.
                    if (maxWidth < 600.dp) ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) { tabItems() }
                    else TabRow(selectedTabIndex = tab) { tabItems() }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (tab) {
                        0 -> ProviderTab(controller, draft) { draft = it }
                        1 -> CoachTab(controller, draft) { draft = it }
                        2 -> EngineTab(controller, draft) { draft = it }
                        3 -> PlayTab(draft) { draft = it }
                        4 -> AboutTab(controller)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    openFolder?.let { open -> TextButton(shape = ButtonShape, onClick = { open(controller.homeDir) }) { Text("Open config folder") } }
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
                (if (controller.keysEncrypted) "Saved encrypted ($secretStorageName)." else "Saved unencrypted in settings.json, in your user folder.") +
                    if (environmentKeys) " Or write \${env:OPENROUTER_API_KEY} to read it from the environment." else "",
            )
        },
    )

    ModelPicker(controller, s, kind, profile.baseUrl, profile.model) { setProfile(profile.copy(model = it)) }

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
    openFolder?.let { open ->
        Row {
            TextButton(shape = ButtonShape, onClick = { open(controller.promptsDir) }) { Text("Open prompts folder") }
        }
    }
    // The prompts folder is only reachable where it can be opened (desktop).
    if (openFolder != null) Hint("Personas are the .md files in prompts/system; add a file to add a persona. The message templates are in prompts/.")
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
    if (controller.bundledEngine) {
        Hint("Stockfish comes with the app.")
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Field("Stockfish path", e.path) { set(s.copy(engine = e.copy(path = it))) } }
            pickEngineFile?.let { pick ->
                Spacer(Modifier.width(8.dp))
                OutlinedButton(shape = ButtonShape, onClick = {
                    pick()?.let { set(s.copy(engine = e.copy(path = it))) }
                }) { Text("Browse") }
            }
        }
        Hint("Leave blank to use Stockfish from ${controller.enginesDir} or PATH.")
    }
    IntSlider("Search depth", e.depth, 6..30) { set(s.copy(engine = e.copy(depth = it))) }
    IntSlider("Lines (MultiPV)", e.multiPv, 1..5) { set(s.copy(engine = e.copy(multiPv = it))) }
    IntSlider("Threads", e.threads, 1..(Runtime.getRuntime().availableProcessors().coerceAtLeast(1))) { set(s.copy(engine = e.copy(threads = it))) }
    NumberField("Hash (MB)", e.hashMb) { set(s.copy(engine = e.copy(hashMb = it))) }
}

@Composable
private fun PlayTab(s: AppSettings, set: (AppSettings) -> Unit) {
    val p = s.play
    val b = s.board
    Text("Opponent", fontSize = 14.sp)
    OpponentPicker(p.opponent) { set(s.copy(play = p.copy(opponent = it))) }
    Hint(
        when (p.opponent) {
            Opponent.STOCKFISH -> "Stockfish is a chess engine. Below full strength it makes weaker moves on purpose; its limited mode goes down to 1320."
            Opponent.MAIA -> "Maia plays the moves a person of the chosen rating would likely play, mistakes included. Stockfish still does all the analysis."
            Opponent.FREE_PLAY -> "You move both sides."
        }
    )
    if (p.vsEngine) IntSlider("Opponent strength (Elo)", p.elo, p.opponent.eloRange, step = 10) { set(s.copy(play = p.withElo(it))) }
    if (p.opponent == Opponent.STOCKFISH) {
        IntSlider("Opponent think time (ms)", p.engineMovetimeMs.toInt(), 100..5000, step = 100) { set(s.copy(play = p.copy(engineMovetimeMs = it.toLong()))) }
    }
    SectionTitle("Board")
    Toggle("Coordinates", b.showCoordinates) { set(s.copy(board = b.copy(showCoordinates = it))) }
    Toggle("Show legal moves", b.showLegalMoves) { set(s.copy(board = b.copy(showLegalMoves = it))) }
    Toggle("Eval bar", b.showEvalBar) { set(s.copy(board = b.copy(showEvalBar = it))) }
    Toggle("Move sound", b.moveSound) { set(s.copy(board = b.copy(moveSound = it))) }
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
internal fun Hint(text: String, isError: Boolean = false) =
    Text(text, fontSize = 12.sp, color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)

