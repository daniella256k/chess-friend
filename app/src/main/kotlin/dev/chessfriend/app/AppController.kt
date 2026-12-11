package dev.chessfriend.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.chessfriend.analysis.AnalysisSettings
import dev.chessfriend.analysis.Analyzer
import dev.chessfriend.analysis.ClassificationThresholds
import dev.chessfriend.analysis.MoveClass
import dev.chessfriend.analysis.MoveInsight
import dev.chessfriend.analysis.PositionInsight
import dev.chessfriend.coach.BriefBuilder
import dev.chessfriend.coach.BriefInput
import dev.chessfriend.coach.BriefSettings
import dev.chessfriend.coach.CoachSession
import dev.chessfriend.coach.CoachSettings
import dev.chessfriend.config.AppPaths
import dev.chessfriend.config.AppSettings
import dev.chessfriend.config.PromptLibrary
import dev.chessfriend.config.SettingsStore
import dev.chessfriend.core.Color
import dev.chessfriend.core.Game
import dev.chessfriend.core.GameStatus
import dev.chessfriend.core.MoveRecord
import dev.chessfriend.core.PieceType
import dev.chessfriend.core.Square
import dev.chessfriend.core.UciMove
import dev.chessfriend.engine.EngineLocator
import dev.chessfriend.engine.EngineOptions
import dev.chessfriend.engine.SearchLimits
import dev.chessfriend.engine.Strength
import dev.chessfriend.engine.UciEngine
import dev.chessfriend.llm.GenerationOptions
import dev.chessfriend.llm.LlmEvent
import dev.chessfriend.llm.LlmProvider
import dev.chessfriend.llm.OpenAiCompatibleProvider
import dev.chessfriend.llm.ProviderConfig
import dev.chessfriend.llm.TRUNCATED_REPLY_NOTICE
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/** What the board shows. Rebuilt after every change to the game. */
data class BoardUi(
    val fen: String,
    val moves: List<MoveRecord>,
    val sideToMove: Color,
    val status: GameStatus,
    val lastMove: MoveRecord?,
)

sealed interface EngineStatus {
    data object Starting : EngineStatus
    data class Ready(val name: String) : EngineStatus
    data class Missing(val message: String) : EngineStatus
}

enum class EntryKind { MOVE_REVIEW, POSITION_REVIEW, QUESTION, ANSWER, INFO }

data class CoachEntry(
    val id: Long,
    val kind: EntryKind,
    val title: String,
    val text: String = "",
    val reasoning: String = "",
    val streaming: Boolean = false,
    val error: String? = null,
    val notices: List<String> = emptyList(),
    val classification: MoveClass? = null,
    /** The exact user message sent, for "what did the coach see?". */
    val prompt: String? = null,
    val usage: String? = null,
    /** What the entry is waiting on before any text arrives ("Waiting for Stockfish's reply"). */
    val status: String? = null,
)

/**
 * The app's state holder. Owns the game, the engines and the coach session,
 * and exposes Compose state for the UI. All mutation happens on the Swing
 * main thread (its [scope] uses Dispatchers.Main).
 */
class AppController(
    private val store: SettingsStore = SettingsStore(AppPaths.home),
    private val prompts: PromptLibrary = PromptLibrary(AppPaths.prompts),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val http = OpenAiCompatibleProvider.defaultClient()
    private val ids = AtomicLong()

    var settings by mutableStateOf(store.load())
        private set
    var personas by mutableStateOf(emptyList<String>())
        private set

    private var game = Game()
    var board by mutableStateOf(snapshot())
        private set
    var flipped by mutableStateOf(false)

    var engineStatus by mutableStateOf<EngineStatus>(EngineStatus.Starting)
        private set
    var engineThinking by mutableStateOf(false)
        private set
    /** Insight for the position on the board (eval bar, engine lines). */
    var currentInsight by mutableStateOf<PositionInsight?>(null)
        private set
    var moveClasses by mutableStateOf<Map<Int, MoveClass>>(emptyMap())
        private set
    var pendingPromotion by mutableStateOf<Pair<Square, Square>?>(null)
        private set

    val coachEntries = mutableStateListOf<CoachEntry>()
    var coachBusy by mutableStateOf(false)
        private set
    private var activeCoachEntry: Long? = null

    private var analysisEngine: UciEngine? = null
    private var opponentEngine: UciEngine? = null
    private var analyzer = Analyzer(null)
    private val briefBuilder = BriefBuilder()
    private val moveInsights = mutableMapOf<Int, MoveInsight>()
    private val session: CoachSession

    private var gameGeneration = 0
    private var coachJob: Job? = null
    private var opponentJob: Deferred<MoveRecord?>? = null
    private var evalJob: Job? = null

    init {
        prompts.ensureDefaults()
        personas = prompts.systemPrompts()
        session = CoachSession(createProvider(settings), prompts.load(settings.coach.systemPrompt), coachSettings(settings))
        applyNonEngineSettings(settings)
        flipped = settings.play.vsEngine && settings.play.playerColor == Color.BLACK
        startEngines()
    }

    // game actions

    /** The player that the coach addresses: the human's colour vs the engine, otherwise whoever moved. */
    val playerColor: Color
        get() = if (settings.play.vsEngine) settings.play.playerColor else board.lastMove?.color ?: Color.WHITE

    /** True while the board takes the human's moves: not during the engine's turn or (by default) while the coach talks. */
    val humanToMove: Boolean
        get() = !board.status.isOver && !engineThinking && !(coachBusy && settings.coach.lockBoardWhileCoaching) &&
            (!settings.play.vsEngine || board.sideToMove == settings.play.playerColor || engineStatus !is EngineStatus.Ready)

    fun onUserMove(from: Square, to: Square) {
        if (!humanToMove) return
        val legal = game.position.legalMovesFrom(from).filter { it.to == to }
        when {
            legal.isEmpty() -> return
            legal.any { it.promotion != null } -> pendingPromotion = from to to
            else -> playHuman(legal.first())
        }
    }

    fun choosePromotion(type: PieceType?) {
        val (from, to) = pendingPromotion ?: return
        pendingPromotion = null
        if (type != null) playHuman(UciMove(from, to, type))
    }

    fun newGame() {
        stopCoach()
        cancelGameJobs()
        gameGeneration++
        game = Game()
        moveInsights.clear()
        moveClasses = emptyMap()
        session.clear()
        coachEntries.clear()
        flipped = settings.play.vsEngine && settings.play.playerColor == Color.BLACK
        scope.launch { runCatching { analysisEngine?.newGame(); opponentEngine?.newGame() } }
        refresh()
        maybeEngineMove()
    }

    fun undo() {
        stopCoach()
        cancelGameJobs()
        // Against the engine, take back the engine's reply too so it's the player's turn again.
        game.undo()?.let { forget(it) }
        if (settings.play.vsEngine && game.sideToMove != settings.play.playerColor) game.undo()?.let { forget(it) }
        refresh()
        maybeEngineMove()
    }

    fun flip() { flipped = !flipped }

    fun copyPgn() {
        val white = if (settings.play.vsEngine && settings.play.playerColor == Color.BLACK) "Stockfish" else "Player"
        val black = if (settings.play.vsEngine && settings.play.playerColor == Color.WHITE) "Stockfish" else "Player"
        val sel = java.awt.datatransfer.StringSelection(game.pgn(white, black))
        java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(sel, sel)
    }

    /**
     * One turn: the human's move, then (against the engine) Stockfish's reply,
     * then a single coach review covering both. The review entry appears at
     * once and waits for the reply, so the board stays locked from the
     * human's move until the coach has finished.
     */
    private fun playHuman(move: UciMove) {
        val record = game.play(move) ?: return
        refresh()
        analyse(record)
        val reply = maybeEngineMove()
        // No auto-review until a model is configured: the empty coach panel explains what's missing.
        if (settings.coach.autoReview && configProblem() == null) {
            coachJob = startMoveReview(record) { reply?.await() }
        }
    }

    /**
     * Starts the engine's move when it's the engine's turn. The returned
     * Deferred lives in the controller's scope, not the coach's, so stopping
     * the coach never stops Stockfish from replying.
     */
    private fun maybeEngineMove(): Deferred<MoveRecord?>? {
        val play = settings.play
        if (!play.vsEngine || game.status.isOver || game.sideToMove == play.playerColor) return null
        val engine = opponentEngine ?: return null
        val generation = gameGeneration
        opponentJob?.cancel()
        engineThinking = true
        return scope.async {
            try {
                val started = System.currentTimeMillis()
                val move = engine.bestMove(game.position.fen, SearchLimits(depth = null, movetimeMs = play.engineMovetimeMs), Strength(play.engineElo))
                // A tiny pause so the reply doesn't feel instantaneous.
                delay((350 - (System.currentTimeMillis() - started)).coerceAtLeast(0))
                if (generation != gameGeneration || move == null) return@async null
                val record = game.play(move) ?: return@async null
                refresh()
                analyse(record)
                record
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                engineStatus = EngineStatus.Missing("Opponent engine failed: ${e.message}")
                null
            } finally {
                engineThinking = false
            }
        }.also { opponentJob = it }
    }

    /** Classifies [record] (cheap: positions are cached) and refreshes the current eval. */
    private fun analyse(record: MoveRecord) {
        val generation = gameGeneration
        scope.launch {
            try {
                val insight = insightFor(record)
                if (generation != gameGeneration) return@launch
                if (analyzer.hasEngine) moveClasses = moveClasses + (record.ply to insight.classification)
                if (game.position.fen == record.fenAfter) currentInsight = insight.after
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                engineStatus = EngineStatus.Missing("Analysis failed: ${e.message}")
            }
        }
    }

    private suspend fun insightFor(record: MoveRecord): MoveInsight =
        moveInsights[record.ply]?.takeIf { it.move == record } ?: analyzer.move(record).also { moveInsights[record.ply] = it }

    private fun refreshEval() {
        val fen = game.position.fen
        evalJob?.cancel()
        evalJob = scope.launch {
            runCatching { analyzer.position(fen) }.getOrNull()?.let { if (game.position.fen == fen) currentInsight = it }
        }
    }

    private fun forget(record: MoveRecord) {
        moveInsights.remove(record.ply)
        moveClasses = moveClasses - record.ply
    }

    private fun cancelGameJobs() {
        opponentJob?.cancel()
        engineThinking = false
    }

    private fun refresh() {
        board = snapshot()
        currentInsight = currentInsight?.takeIf { it.fen == board.fen }
        if (currentInsight == null) refreshEval()
    }

    private fun snapshot() = BoardUi(game.position.fen, game.moves.toList(), game.sideToMove, game.status, game.lastMove)

    // coach

    fun reviewLastMove() {
        val last = lastPlayerMove() ?: return
        val reply = replyTo(last)
        coachJob = startMoveReview(last) { reply }
    }

    fun reviewPosition() {
        coachJob = launchCoach(EntryKind.POSITION_REVIEW, "Position review") {
            val brief = briefForNow()
            brief to session.reviewPosition(brief, playerColor.displayName)
        }
    }

    fun ask(question: String) {
        val q = question.trim()
        if (q.isEmpty()) return
        coachEntries += CoachEntry(ids.incrementAndGet(), EntryKind.QUESTION, "You", text = q)
        coachJob = launchCoach(EntryKind.ANSWER, "Coach") {
            val brief = briefForNow()
            brief to session.question(brief, q, playerColor.displayName)
        }
    }

    fun stopCoach() {
        coachJob?.cancel()
    }

    fun clearChat() {
        stopCoach()
        session.clear()
        coachEntries.clear()
    }

    /** Reviews [record] together with the opponent's reply, which [awaitReply] supplies (it may still be on its way). */
    private fun startMoveReview(record: MoveRecord, awaitReply: suspend () -> MoveRecord?): Job =
        launchCoach(EntryKind.MOVE_REVIEW, "Review of ${record.numberedSan}") { entryId ->
            if (settings.play.vsEngine && !game.status.isOver) update(entryId) { it.copy(status = "Waiting for Stockfish's reply") }
            val reply = awaitReply()
            update(entryId) {
                it.copy(
                    title = if (reply != null) "Review of ${record.numberedSan} ${if (reply.color == Color.BLACK) reply.san else reply.numberedSan}" else it.title,
                    status = "Analysing",
                )
            }
            val insight = insightFor(record)
            val replyInsight = reply?.let { insightFor(it) }
            update(entryId) { it.copy(classification = insight.classification.takeIf { analyzer.hasEngine }) }
            val brief = brief(replyInsight?.after ?: insight.after, insight, replyInsight)
            brief to session.reviewMove(brief, record.numberedSan, record.color.displayName, reply?.numberedSan)
        }

    /**
     * Runs one coach turn into a new entry. [prepare] computes the brief and
     * returns the stream; anything it throws lands in the entry as an error.
     */
    private fun launchCoach(
        kind: EntryKind,
        title: String,
        prepare: suspend (entryId: Long) -> Pair<String, kotlinx.coroutines.flow.Flow<LlmEvent>>,
    ): Job {
        coachJob?.cancel()
        val id = ids.incrementAndGet()
        coachEntries += CoachEntry(id, kind, title, streaming = true)
        // Set before launching so the board locks in the same frame as the move.
        activeCoachEntry = id
        coachBusy = true
        return scope.launch {
            val text = StringBuilder()
            val reasoning = StringBuilder()
            try {
                configProblem()?.let { throw IllegalStateException(it) }
                val (brief, flow) = prepare(id)
                update(id) { it.copy(prompt = brief, status = "Thinking") }
                flow.collect { event ->
                    when (event) {
                        is LlmEvent.Text -> { text.append(event.delta); update(id) { it.copy(text = text.toString(), status = null) } }
                        is LlmEvent.Reasoning -> { reasoning.append(event.delta); update(id) { it.copy(reasoning = reasoning.toString()) } }
                        is LlmEvent.Notice -> update(id) { it.copy(notices = it.notices + event.message) }
                        is LlmEvent.UsageReport -> update(id) {
                            it.copy(usage = "${event.usage.promptTokens} tokens in, ${event.usage.completionTokens} out" +
                                (event.usage.cachedTokens?.takeIf { c -> c > 0 }?.let { c -> ", $c cached" } ?: ""))
                        }
                        is LlmEvent.Finished -> if (event.truncated) update(id) { it.copy(notices = it.notices + TRUNCATED_REPLY_NOTICE) }
                    }
                }
                update(id) { it.copy(streaming = false, status = null) }
            } catch (e: CancellationException) {
                update(id) { it.copy(streaming = false, status = null, notices = it.notices + "Stopped.") }
                throw e
            } catch (e: Exception) {
                update(id) { it.copy(streaming = false, status = null, error = e.message ?: e.toString()) }
            } finally {
                // Only the newest turn may unlock: a cancelled older one finishing late must not.
                if (activeCoachEntry == id) {
                    activeCoachEntry = null
                    coachBusy = false
                }
            }
        }
    }

    private fun update(id: Long, change: (CoachEntry) -> CoachEntry) {
        val index = coachEntries.indexOfFirst { it.id == id }
        if (index >= 0) coachEntries[index] = change(coachEntries[index])
    }

    private fun lastPlayerMove(): MoveRecord? =
        game.moves.lastOrNull { !settings.play.vsEngine || it.color == settings.play.playerColor }

    /** The opponent's move right after [record], when it has been played and we're playing the engine. */
    private fun replyTo(record: MoveRecord): MoveRecord? =
        if (settings.play.vsEngine) game.moves.getOrNull(record.ply + 1) else null

    /** Brief for questions and position reviews: the board as it is, plus the student's last move and its reply. */
    private suspend fun briefForNow(): String {
        val last = lastPlayerMove()
        val insight = last?.let { insightFor(it) }
        val reply = last?.let { replyTo(it) }?.let { insightFor(it) }
        return brief(analyzer.position(game.position.fen), insight, reply)
    }

    private fun brief(current: PositionInsight, reviewed: MoveInsight?, reply: MoveInsight?): String {
        val player = reviewed?.move?.color ?: playerColor
        val play = settings.play
        val opponent = if (play.vsEngine) "Stockfish limited to about ${play.engineElo} Elo" else null
        return briefBuilder.build(BriefInput(player, game.moves.toList(), game.startFen, current, reviewed, reply, opponent))
    }

    /** Why the coach can't be asked yet, in words for the user. */
    fun configProblem(): String? {
        val kind = settings.provider.active
        val profile = settings.activeProfile
        return when {
            profile.model.isBlank() -> "No model selected. Pick one in Settings, Provider tab."
            kind.apiKeyRequired && store.resolveKey(profile.apiKey).isBlank() -> "No API key for ${kind.displayName}. Add one in Settings, Provider tab."
            else -> null
        }
    }

    // settings & engines

    fun saveSettings(new: AppSettings) {
        val old = settings
        settings = store.save(new)
        personas = prompts.systemPrompts()
        applyNonEngineSettings(settings)
        if (old.engine.copy(depth = 0, movetimeMs = 0, multiPv = 0) != settings.engine.copy(depth = 0, movetimeMs = 0, multiPv = 0)) {
            startEngines()
        } else if (old.engine != settings.engine) {
            analyzer.clearCache()
            refreshEval()
        }
        if (old.play != settings.play && !engineThinking) maybeEngineMove()
    }

    fun selectPersona(name: String) = saveSettings(settings.copy(coach = settings.coach.copy(systemPrompt = name)))

    fun reloadPrompts() {
        personas = prompts.systemPrompts()
        session.prompts = prompts.load(settings.coach.systemPrompt)
    }

    fun listModels(onResult: (Result<List<String>>) -> Unit, draft: AppSettings) {
        scope.launch {
            onResult(runCatching { createProvider(draft).listModels().map { it.id } })
        }
    }

    val keysEncrypted: Boolean get() = store.keysEncrypted
    val homeDir get() = AppPaths.home
    val promptsDir get() = AppPaths.prompts
    val enginesDir get() = AppPaths.engines

    private fun applyNonEngineSettings(s: AppSettings) {
        session.provider = createProvider(s)
        session.prompts = prompts.load(s.coach.systemPrompt)
        session.settings = coachSettings(s)
        briefBuilder.settings = BriefSettings(
            historyPositions = s.coach.historyPositions,
            includeEngineLines = s.coach.includeEngineLines,
            includeBoards = s.coach.includeBoards,
        )
        analyzer.settings = analysisSettings(s)
    }

    private fun startEngines() {
        val engineSettings = settings.engine
        engineStatus = EngineStatus.Starting
        val oldA = analysisEngine
        val oldO = opponentEngine
        analysisEngine = null
        opponentEngine = null
        analyzer = Analyzer(null, analysisSettings(settings))
        scope.launch(Dispatchers.IO) { oldA?.close(); oldO?.close() }
        scope.launch {
            val file = EngineLocator.find(engineSettings.path, listOf(AppPaths.engines))
            if (file == null) {
                engineStatus = EngineStatus.Missing("Stockfish not found. Set its path in Settings, Engine tab.")
                refreshEval()
                return@launch
            }
            try {
                val options = EngineOptions(engineSettings.threads, engineSettings.hashMb)
                val a = UciEngine.start(file.absolutePath, options)
                val o = UciEngine.start(file.absolutePath, EngineOptions(threads = 1, hashMb = 32))
                analysisEngine = a
                opponentEngine = o
                analyzer = Analyzer(a, analysisSettings(settings))
                engineStatus = EngineStatus.Ready(a.name)
                refreshEval()
                game.moves.forEach { analyse(it) }
                maybeEngineMove()
            } catch (e: Exception) {
                engineStatus = EngineStatus.Missing(e.message ?: "Engine failed to start")
            }
        }
    }

    private fun analysisSettings(s: AppSettings) = AnalysisSettings(
        limits = if (s.engine.movetimeMs > 0) SearchLimits(depth = null, movetimeMs = s.engine.movetimeMs) else SearchLimits(depth = s.engine.depth),
        multiPv = s.engine.multiPv,
        thresholds = ClassificationThresholds(
            inaccuracy = s.coach.inaccuracyThreshold,
            mistake = s.coach.mistakeThreshold,
            blunder = s.coach.blunderThreshold,
        ),
    )

    private fun coachSettings(s: AppSettings) = CoachSettings(
        model = s.activeProfile.model,
        generation = GenerationOptions(
            temperature = s.generation.temperature.takeIf { s.generation.temperatureEnabled },
            maxTokens = s.generation.maxTokens.takeIf { s.generation.maxTokensEnabled },
            reasoningEffort = s.generation.reasoningEffort,
        ),
        historyMessages = s.coach.historyMessages,
    )

    private fun createProvider(s: AppSettings): LlmProvider {
        val kind = s.provider.active
        val profile = s.provider.profile(kind)
        return OpenAiCompatibleProvider(ProviderConfig(kind, profile.baseUrl, store.resolveKey(profile.apiKey)), http)
    }

    fun shutdown() {
        scope.cancel()
        analysisEngine?.close()
        opponentEngine?.close()
        http.close()
    }
}
