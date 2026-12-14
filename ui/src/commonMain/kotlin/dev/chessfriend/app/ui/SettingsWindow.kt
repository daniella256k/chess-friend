package dev.chessfriend.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chessfriend.app.AppController
import dev.chessfriend.config.AppSettings
import dev.chessfriend.config.CoachPrefs
import dev.chessfriend.config.EngineSettings
import dev.chessfriend.config.GenerationSettings
import dev.chessfriend.config.Opponent
import dev.chessfriend.config.ProviderProfile
import dev.chessfriend.config.ReasoningSetting
import dev.chessfriend.llm.ProviderKind
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Settings, edited as a draft and saved on "Save". Only the things worth a
 * UI live here; everything else (thresholds, prompt text) is in files.
 */
@Composable
fun SettingsWindow(controller: AppController, coaches: CoachManager, onClose: () -> Unit) {
    PlatformDialog(title = "Settings", width = 720.dp, height = 680.dp, onClose = onClose) {
        SettingsContent(controller, onClose, onManageCoaches = coaches::open)
        // Opened from inside this window, so it belongs to it and stays in front of it.
        if (coaches.isOpen) CoachManagerWindow(controller, coaches)
    }
}

/** Settings as a full-screen page with a back button, for phones. */
@Composable
fun SettingsPage(controller: AppController, onClose: () -> Unit, onManageCoaches: () -> Unit = {}, initialTab: Int = 0) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose, Modifier.size(48.dp)) { Icon(AppIcons.Back, "Back") }
                Text("Settings", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            Box(Modifier.weight(1f)) { SettingsContent(controller, onClose, onManageCoaches, initialTab) }
        }
    }
}

private val tabs = listOf("Provider", "Coach", "Engine", "Play & Board", "About")

/** The settings UI without its window, so it can also be rendered headlessly. */
@Composable
fun SettingsContent(controller: AppController, onClose: () -> Unit, onManageCoaches: () -> Unit = {}, initialTab: Int = 0) {
    var edited by remember { mutableStateOf(controller.settings) }
    // The coach is chosen live, not on Save: an old draft could bring back one that was just renamed or deleted.
    val draft = edited.copy(coach = edited.coach.copy(systemPrompt = controller.settings.coach.systemPrompt))
    var tab by remember { mutableIntStateOf(initialTab) }
    val changed = draft != controller.settings

    ChessFriendTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column {
                // The same buttons as the main screen's, the current tab filled.
                ShrinkRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    tabs.forEachIndexed { i, name ->
                        RowButton(name, { tab = i }, style = if (tab == i) RowButtonStyle.Tonal else RowButtonStyle.Outlined)
                    }
                }
                // Keyed by tab, so each one opens at its top.
                key(tab) {
                    val scroll = rememberScrollState()
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 16.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(24.dp),
                        ) {
                            when (tab) {
                                0 -> ProviderTab(controller, draft) { edited = it }
                                1 -> CoachTab(controller, draft, onManageCoaches) { edited = it }
                                2 -> EngineTab(controller, draft) { edited = it }
                                3 -> PlayTab(draft) { edited = it }
                                4 -> AboutTab(controller)
                            }
                        }
                        VerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 4.dp))
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 20.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ShrinkRow(Modifier.weight(1f)) {
                        openFolder?.let { open -> RowButton("Open Config Folder", { open(controller.homeDir) }, style = RowButtonStyle.Text) }
                    }
                    Spacer(Modifier.width(8.dp))
                    RowButton(if (changed) "Cancel" else "Close", onClose, style = RowButtonStyle.Text)
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { controller.saveSettings(draft); onClose() },
                        enabled = changed, shape = ButtonShape, modifier = Modifier.heightIn(min = 40.dp),
                    ) { Text("Save", maxLines = 1) }
                }
            }
        }
    }
}

@Composable
private fun ProviderTab(controller: AppController, s: AppSettings, set: (AppSettings) -> Unit) {
    val kind = s.provider.active
    val profile = s.provider.profile(kind)
    val g = s.generation
    fun setProfile(p: ProviderProfile) = set(s.copy(provider = s.provider.withProfile(kind, p)))
    fun setGeneration(new: GenerationSettings) = set(s.copy(generation = new))

    Group("Provider") {
        Choice("Service", kind, ProviderKind.entries, { it.displayName }) { set(s.copy(provider = s.provider.copy(active = it))) }
        Field("Base URL", profile.baseUrl) { setProfile(profile.copy(baseUrl = it)) }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Field(
                "API key" + if (!kind.apiKeyRequired) " (optional)" else "", profile.apiKey,
                // A reference to an environment variable is no secret, so it stays readable.
                transformation = if (profile.apiKey.contains("\${")) VisualTransformation.None else PasswordVisualTransformation(),
            ) { setProfile(profile.copy(apiKey = it)) }
            Hint(
                (if (controller.keysEncrypted) "Saved encrypted ($secretStorageName)." else "Saved unencrypted in settings.json, in your user folder.") +
                    if (environmentKeys) " Or write \${env:OPENROUTER_API_KEY} to read it from the environment." else "",
            )
        }
        ModelPicker(controller, s, kind, profile.baseUrl, profile.model) { setProfile(profile.copy(model = it)) }
    }

    Group("Request options") {
        Toggle("Temperature", g.temperatureEnabled, hint = if (g.temperatureEnabled) null else "Using the model's default") { setGeneration(g.copy(temperatureEnabled = it)) }
        if (g.temperatureEnabled) {
            SliderRow("Value", "%.2f".format(Locale.ROOT, g.temperature), g.temperature.toFloat(), 0f..2f) {
                setGeneration(g.copy(temperature = (it * 100).roundToInt() / 100.0))
            }
        }
        Toggle("Limit reply length", g.maxTokensEnabled, hint = if (g.maxTokensEnabled) null else "No limit is sent") { setGeneration(g.copy(maxTokensEnabled = it)) }
        if (g.maxTokensEnabled) NumberRow("Max tokens", g.maxTokens) { setGeneration(g.copy(maxTokens = it)) }
        Choice("Reasoning effort", g.reasoningEffort, ReasoningSetting.entries, { it.effort?.wire?.replaceFirstChar(Char::uppercase) ?: "Model default" }) {
            setGeneration(g.copy(reasoningEffort = it))
        }
    }
}

@Composable
private fun CoachTab(controller: AppController, s: AppSettings, onManageCoaches: () -> Unit, set: (AppSettings) -> Unit) {
    val c = s.coach
    fun setCoach(new: CoachPrefs) = set(s.copy(coach = new))

    Group("Persona") {
        Choice("Coach", c.systemPrompt, controller.personas, { it }, hint = "Changes right away, without Save.", onChange = controller::selectPersona)
        SettingRow("Coaches", hint = "Write your own, or edit the ones that come with the app.") { RowButton("Manage Coaches", onManageCoaches) }
        // The prompts folder is only reachable where it can be opened (desktop).
        openFolder?.let { open ->
            SettingRow("Prompt files", hint = "Coaches are the .md files in prompts/system. The message templates are in prompts/.") {
                RowButton("Open Folder", { open(controller.promptsDir) })
            }
        }
    }

    Group("Reviews") {
        Toggle("Auto-review my moves", c.autoReview) { setCoach(c.copy(autoReview = it)) }
        val delay = c.reviewDelaySeconds
        SliderRow(
            "Wait before reviewing", if (delay == 0.0) "None" else "%.1f s".format(Locale.ROOT, delay), delay.toFloat(), 0f..10f,
            enabled = c.autoReview,
            hint = "Counted from the opponent's reply. Moving again restarts the wait and interrupts a review in progress; the next review covers every move since the last one.",
        ) { setCoach(c.copy(reviewDelaySeconds = (it * 2).roundToInt() / 2.0)) }
        if (openFolder != null) Hint("The win % drops that count as an inaccuracy, mistake or blunder are in settings.json, under \"coach\".")
    }

    Group("What the coach sees") {
        Toggle("Engine lines", c.includeEngineLines) { setCoach(c.copy(includeEngineLines = it)) }
        Toggle("ASCII boards", c.includeBoards) { setCoach(c.copy(includeBoards = it)) }
        IntSlider("Previous positions", c.historyPositions, 0..8, enabled = c.includeBoards) { setCoach(c.copy(historyPositions = it)) }
        IntSlider("Chat messages remembered", c.historyMessages, 0..30) { setCoach(c.copy(historyMessages = it)) }
    }
}

@Composable
private fun EngineTab(controller: AppController, s: AppSettings, set: (AppSettings) -> Unit) {
    val e = s.engine
    fun setEngine(new: EngineSettings) = set(s.copy(engine = new))

    Group("Stockfish") {
        if (controller.bundledEngine) {
            Hint("Stockfish comes with the app.")
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Field("Stockfish path", e.path, trailing = pickEngineFile?.let { pick ->
                    { RowButton("Browse", { pick()?.let { setEngine(e.copy(path = it)) } }, Modifier.padding(end = 4.dp), style = RowButtonStyle.Text) }
                }) { setEngine(e.copy(path = it)) }
                Hint("Leave blank to use Stockfish from ${controller.enginesDir} or PATH.")
            }
        }
    }

    Group("Analysis") {
        IntSlider("Search depth", e.depth, 6..30) { setEngine(e.copy(depth = it)) }
        IntSlider("Lines (MultiPV)", e.multiPv, 1..5) { setEngine(e.copy(multiPv = it)) }
        IntSlider("Threads", e.threads, 1..Runtime.getRuntime().availableProcessors().coerceAtLeast(1)) { setEngine(e.copy(threads = it)) }
        NumberRow("Hash (MB)", e.hashMb) { setEngine(e.copy(hashMb = it)) }
    }
}

@Composable
private fun PlayTab(s: AppSettings, set: (AppSettings) -> Unit) {
    val p = s.play
    val b = s.board

    Group("Opponent") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OpponentPicker(p.opponent) { set(s.copy(play = p.copy(opponent = it))) }
            Hint(
                when (p.opponent) {
                    Opponent.STOCKFISH -> "Stockfish is a chess engine. Below full strength it makes weaker moves on purpose; its limited mode goes down to 1320."
                    Opponent.MAIA -> "Maia plays the moves a person of the chosen rating would likely play, mistakes included. Stockfish still does all the analysis."
                    Opponent.FREE_PLAY -> "You move both sides."
                }
            )
        }
        if (p.vsEngine) IntSlider("Strength (Elo)", p.elo, p.opponent.eloRange, step = 10) { set(s.copy(play = p.withElo(it))) }
        if (p.opponent == Opponent.STOCKFISH) {
            IntSlider("Think time", p.engineMovetimeMs.toInt(), 100..5000, step = 100, unit = " ms") { set(s.copy(play = p.copy(engineMovetimeMs = it.toLong()))) }
        }
    }

    Group("Board") {
        Toggle("Coordinates", b.showCoordinates) { set(s.copy(board = b.copy(showCoordinates = it))) }
        Toggle("Legal moves", b.showLegalMoves) { set(s.copy(board = b.copy(showLegalMoves = it))) }
        Toggle("Eval bar", b.showEvalBar) { set(s.copy(board = b.copy(showEvalBar = it))) }
        Toggle("Move sound", b.moveSound) { set(s.copy(board = b.copy(moveSound = it))) }
    }
}

// The building blocks: titled groups of rows, each with its label on the left and its control on the right.

/** A titled section, with the same heading as the main screen's side column. */
@Composable
internal fun Group(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(title)
        content()
    }
}

@Composable
private fun SettingRow(label: String, modifier: Modifier = Modifier, hint: String? = null, control: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 14.sp)
            hint?.let { Hint(it) }
        }
        Spacer(Modifier.width(16.dp))
        control()
    }
}

/** A switch; the whole row flips it. */
@Composable
private fun Toggle(label: String, value: Boolean, hint: String? = null, onChange: (Boolean) -> Unit) {
    SettingRow(label, Modifier.clip(RoundedCornerShape(6.dp)).toggleable(value, role = Role.Switch, onValueChange = onChange), hint) {
        // Shrunk toward its right edge, so it lines up with the other controls.
        Switch(value, onCheckedChange = null, Modifier.graphicsLayer(scaleX = 0.8f, scaleY = 0.8f, transformOrigin = TransformOrigin(1f, 0.5f)))
    }
}

@Composable
private fun <T> Choice(label: String, value: T, options: List<T>, name: (T) -> String, hint: String? = null, onChange: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SettingRow(label, hint = hint) {
        Box {
            RowButton("${name(value)} \u25BE", { open = true })
            DropdownMenu(open, { open = false }) {
                options.forEach { o ->
                    DropdownMenuItem(
                        text = { Text(name(o), fontWeight = if (o == value) FontWeight.Bold else null) },
                        onClick = { open = false; onChange(o) },
                    )
                }
            }
        }
    }
}

/** Label, slider and value on one line; on phones the slider gets a line of its own. */
@Composable
private fun SliderRow(
    label: String, shown: String, value: Float, range: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true, hint: String? = null, onChange: (Float) -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val labelText: @Composable (Modifier) -> Unit = { Text(label, it, fontSize = 14.sp, color = if (enabled) MaterialTheme.colorScheme.onSurface else muted) }
    val valueText: @Composable (Modifier) -> Unit = {
        Text(
            shown, it, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, maxLines = 1,
            color = if (enabled) MaterialTheme.colorScheme.primary else muted,
        )
    }
    val slider: @Composable (Modifier) -> Unit = { SlimSlider(value.coerceIn(range), onChange, it, enabled = enabled, valueRange = range) }
    Column {
        BoxWithConstraints {
            if (maxWidth >= 520.dp) {
                Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    labelText(Modifier.width(190.dp))
                    slider(Modifier.weight(1f))
                    valueText(Modifier.width(76.dp))
                }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    Row { labelText(Modifier.weight(1f)); valueText(Modifier) }
                    slider(Modifier.fillMaxWidth())
                }
            }
        }
        hint?.let { Hint(it) }
    }
}

@Composable
private fun IntSlider(label: String, value: Int, range: IntRange, step: Int = 1, unit: String = "", enabled: Boolean = true, onChange: (Int) -> Unit) =
    SliderRow(label, "$value$unit", value.toFloat(), range.first.toFloat()..range.last.toFloat(), enabled) {
        onChange(((it / step).roundToInt() * step).coerceIn(range))
    }

@Composable
private fun Field(
    label: String, value: String,
    transformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
    onChange: (String) -> Unit,
) = OutlinedTextField(
    value, onChange, label = { Text(label) }, singleLine = true, textStyle = FieldStyle,
    visualTransformation = transformation, trailingIcon = trailing, modifier = Modifier.fillMaxWidth(),
)

@Composable
private fun NumberRow(label: String, value: Int, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    SettingRow(label) {
        OutlinedTextField(
            // Seven digits cover every range here and always fit an Int.
            text, { t -> text = t.filter(Char::isDigit).take(7); text.toIntOrNull()?.let(onChange) },
            singleLine = true, textStyle = FieldStyle.copy(textAlign = TextAlign.End),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            // Left empty, it shows the number still in effect again.
            modifier = Modifier.width(110.dp).onFocusChanged { if (!it.isFocused) text = value.toString() },
        )
    }
}

/** Text in the settings' fields, the size of the labels around them. */
internal val FieldStyle: TextStyle
    @Composable get() = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp)

@Composable
internal fun Hint(text: String) =
    Text(text, fontSize = 12.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
