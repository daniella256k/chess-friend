package dev.chessfriend.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.chessfriend.analysis.AnalysisSettings
import dev.chessfriend.analysis.Analyzer
import dev.chessfriend.analysis.ClassificationThresholds
import dev.chessfriend.analysis.KeyMoments
import dev.chessfriend.analysis.MoveClass
import dev.chessfriend.analysis.MoveInsight
import dev.chessfriend.analysis.PositionInsight
import dev.chessfriend.coach.BriefBuilder
import dev.chessfriend.coach.BriefInput
import dev.chessfriend.coach.BriefSettings
import dev.chessfriend.coach.CoachSession
import dev.chessfriend.coach.CoachSettings
import dev.chessfriend.coach.GameBriefInput
import dev.chessfriend.coach.ReviewText
import dev.chessfriend.config.AppPaths
import dev.chessfriend.config.AppSettings
import dev.chessfriend.config.CoachFile
import dev.chessfriend.config.EngineSettings
import dev.chessfriend.config.Opponent
import dev.chessfriend.config.PlaySettings
import dev.chessfriend.config.PromptLibrary
import dev.chessfriend.config.SettingsStore
import dev.chessfriend.core.Color
import dev.chessfriend.core.EndReason
import dev.chessfriend.core.Game
import dev.chessfriend.core.GameSource
import dev.chessfriend.core.GameStatus
import dev.chessfriend.core.MoveRecord
import dev.chessfriend.core.OpeningMatch
import dev.chessfriend.core.Openings
import dev.chessfriend.core.PieceType
import dev.chessfriend.core.Position
import dev.chessfriend.core.Square
import dev.chessfriend.app.ui.MoveSound
import dev.chessfriend.core.UciMove
import dev.chessfriend.engine.EngineException
import dev.chessfriend.engine.EngineLocator
import dev.chessfriend.engine.EngineOptions
import dev.chessfriend.engine.SearchLimits
import dev.chessfriend.engine.Strength
import dev.chessfriend.engine.UciEngine
import dev.chessfriend.maia.MaiaPlayer
import dev.chessfriend.llm.GenerationOptions
import dev.chessfriend.llm.LlmEvent
import dev.chessfriend.llm.LlmProvider
import dev.chessfriend.llm.OpenAiCompatibleProvider
import dev.chessfriend.llm.ProviderConfig
import dev.chessfriend.llm.TRUNCATED_REPLY_NOTICE
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong

/** A position of the game and how it was reached. Rebuilt after every change to the game. */
data class BoardUi(
    val fen: String,
    val moves: List<MoveRecord>,
    val sideToMove: Color,
    val status: GameStatus,
    val lastMove: MoveRecord?,
    /** The deepest opening the game has reached; it stays put once the game leaves book. */
    val opening: OpeningMatch?,
)

sealed interface EngineStatus {
    data object Starting : EngineStatus
    data class Ready(val name: String) : EngineStatus
    /** It can't run until something is put right, such as its path. */
    data class Missing(val message: String) : EngineStatus
    /** It crashed, stopped responding or didn't start: worth a restart. */
    data class Failed(val message: String) : EngineStatus
}

enum class EntryKind { MOVE_REVIEW, POSITION_REVIEW, QUESTION, ANSWER, GAME_REVIEW }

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
    /** What the entry is waiting on before any text arrives ("Analysing"). */
    val status: String? = null,
    /** Where the time went: analysis, first token, first text, total. */
    val timing: String? = null,
    /** For a move review: how many plies of the game it reaches. Taking any of them back removes it. */
    val coversPlies: Int? = null,
    /** The reply failed, was stopped or was cut off: the newest such entry offers Retry. */
    val retryable: Boolean = false,
    /** For a game review: the moments and win chances that its text is about. Null until they're worked out. */
    val review: GameReview? = null,
)

/**
 * The app's state holder. Owns the game, the engines and the coach session,
 * and exposes Compose state for the UI. All mutation happens on the UI
 * thread (its [scope] uses Dispatchers.Main).
 */
class AppController(
    /** The config folder: settings.json, api-keys.json, prompts/ and (on desktop) engines/. */
    val homeDir: File = AppPaths.home,
    private val store: SettingsStore = SettingsStore(homeDir),
    private val prompts: PromptLibrary = PromptLibrary(File(homeDir, "prompts")),
    /** Finds the engine binary for the engine settings; null when there is none. */
    private val findEngine: (EngineSettings) -> File? = { EngineLocator.find(it.path, listOf(File(homeDir, "engines").apply { mkdirs() })) },
    /** Shown when [findEngine] finds nothing. */
    private val engineMissingMessage: String = "Stockfish not found. Set its path in Settings, Engine tab.",
    /** Where the game and chat are kept between runs (Android, which may kill the app); null = not kept. */
    private val sessionFile: File? = null,
    /** True when the app ships its own Stockfish (Android): there's no path to set. */
    val bundledEngine: Boolean = false,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val http = OpenAiCompatibleProvider.defaultClient()
    private val ids = AtomicLong()

    var settings by mutableStateOf(store.load())
        private set
    /** The coach personas to choose from. */
    var coaches by mutableStateOf(emptyList<CoachFile>())
        private set
    val personas: List<String> get() = coaches.map { it.name }

    private var game = Game()
    /** The game as it stands, at its latest move. */
    var board by mutableStateOf(snapshot())
        private set
    /** How many moves the player has stepped to while looking back; null at the latest move. */
    private var viewedPly by mutableStateOf<Int?>(null)
    /** What the screen shows: [board], or an earlier position while [lookingBack]. */
    var shown by mutableStateOf(board)
        private set
    /** True while an earlier position is on screen. The game itself is untouched, and carries on meanwhile. */
    val lookingBack: Boolean
        get() = viewedPly != null
    /** The moves to count as shown in the move list; a better line hangs off the move before it. */
    val shownPlies: Int
        get() = line?.start ?: shown.moves.size

    /** The game review on screen instead of the chat, by its chat entry. */
    private var openReviewId by mutableStateOf<Long?>(null)
    val openReview: CoachEntry?
        get() = openReviewId?.let { id -> coachEntries.firstOrNull { it.id == id } }
    /** The part of the open review being read: 0 is the story, then the moments, then the takeaways. */
    var reviewChapter by mutableStateOf(0)
        private set
    /** True while the review plays the moves by itself. */
    var replaying by mutableStateOf(false)
        private set
    private var replayJob: Job? = null
    /** The better line on the board, if one is being shown. */
    private var line by mutableStateOf<LineView?>(null)
    val showingLine: Boolean
        get() = line != null

    /** The board always faces the player's colour, in free play too. */
    val flipped: Boolean
        get() = settings.play.playerColor == Color.BLACK

    var engineStatus by mutableStateOf<EngineStatus>(EngineStatus.Starting)
        private set
    /** Whether Maia can play. It's loaded when first chosen as the opponent. */
    private var maiaStatus by mutableStateOf<EngineStatus>(EngineStatus.Starting)
    /** What stops the analysis engine or the chosen opponent from working, in words for the user. */
    val engineProblem: String?
        get() = listOf(engineStatus, opponentStatus).firstNotNullOfOrNull {
            when (it) {
                is EngineStatus.Missing -> it.message
                is EngineStatus.Failed -> it.message
                else -> null
            }
        }
    private val opponentStatus: EngineStatus
        get() = if (settings.play.opponent == Opponent.MAIA) maiaStatus else engineStatus
    /** True when [restartEngine] has something to restart. */
    val canRestartEngine: Boolean
        get() = engineStatus is EngineStatus.Failed || opponentStatus is EngineStatus.Failed
    /** True when the chosen opponent can make its moves; until then the player may move both sides. */
    private val opponentReady: Boolean
        get() = when (settings.play.opponent) {
            Opponent.STOCKFISH -> engineStatus is EngineStatus.Ready
            Opponent.MAIA -> maiaStatus is EngineStatus.Ready
            Opponent.FREE_PLAY -> false
        }
    var engineThinking by mutableStateOf(false)
        private set
    /** Insight for the position on screen (eval bar, engine lines). */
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
    /** Plies on the board that the reply in flight is about: undoing past them makes it stale. */
    private var activeCoachPlies = 0
    /** The live review in flight, if any: the student's next move interrupts it. */
    private var autoReviewEntry: Long? = null
    /** Entries cancelled by an interruption rather than by Stop. */
    private val interrupted = mutableSetOf<Long>()
    /** Plies the coach has reviewed; the next live review covers the moves from here on. */
    private var reviewedPlies = 0
    /** The wait before the next live review; a new move restarts it. */
    private var pendingReview: Job? = null

    private var analysisEngine: UciEngine? = null
    /** Stockfish as the opponent: a second process, so its moves never wait for the analysis. */
    private var opponentEngine: UciEngine? = null
    private var maia: MaiaPlayer? = null
    private var maiaLoading: Job? = null
    /** Counts calls to [startEngines]: a start overtaken by a newer one closes its engines again. */
    private var engineStarts = 0
    private var analyzer = Analyzer(null)
    private val briefBuilder = BriefBuilder()
    private val moveInsights = MoveInsightCache()
    private val session: CoachSession

    private var gameGeneration = 0
    private var coachJob: Job? = null
    private var opponentJob: Deferred<MoveRecord?>? = null
    private var evalJob: Job? = null
    private var gameAnalysis: Job? = null

    init {
        prompts.ensureDefaults()
        coaches = prompts.coaches()
        if (settings.coach.systemPrompt !in personas) {
            settings = store.save(settings.copy(coach = settings.coach.copy(systemPrompt = "coach")))
        }
        session = CoachSession(createProvider(settings), prompts.load(settings.coach.systemPrompt), coachSettings(settings))
        applyNonEngineSettings(settings)
        // Before the engines start, so they analyse the restored game.
        restoreSession()
        // The opening list takes a moment to load; do it now, off the UI thread.
        scope.launch(Dispatchers.IO) { Openings.preload() }
        scope.launch(Dispatchers.IO) { MoveSound.prepare() }
        startEngines()
        if (settings.play.opponent == Opponent.MAIA) loadMaia()
    }

    // game actions

    /** The player that the coach addresses: the human's colour vs the engine, otherwise whoever moved last [at] that point. */
    private fun playerColor(at: BoardUi): Color =
        if (settings.play.vsEngine) settings.play.playerColor else at.lastMove?.color ?: Color.WHITE

    /** True while the board takes the human's moves: not during the engine's turn, nor while looking back. The coach never locks it. */
    val humanToMove: Boolean
        get() = !lookingBack && openReviewId == null && !board.status.isOver && !engineThinking &&
            (!settings.play.vsEngine || board.sideToMove == settings.play.playerColor || !opponentReady)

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

    /**
     * Shows the position after the first [ply] moves (0 is the start) without
     * changing the game. The last one is the game itself, ready to play on.
     */
    fun view(ply: Int) {
        stopReplay()
        showPly(ply)
    }

    /** Where stepping forward ends: an older review covers only the moves up to it. */
    private val lastPly: Int get() = openReview?.review?.plies?.coerceAtMost(game.moves.size) ?: game.moves.size

    private fun showPly(ply: Int) {
        val target = ply.coerceIn(0, lastPly)
        // While a review is open, stepping onto one of its moments opens that one.
        openReview?.review?.moments?.indexOfFirst { it.ply == target }?.takeIf { it >= 0 }?.let { reviewChapter = it + 1 }
        if (target == shown.moves.size && line == null) return
        line = null
        pendingPromotion = null
        viewedPly = target.takeIf { it < game.moves.size }
        refreshShown()
    }

    val canStepBack: Boolean get() = shown.moves.isNotEmpty()
    val canStepForward: Boolean get() = line?.let { it.step < it.moves.size } ?: (shown.moves.size < lastPly)

    fun stepBack() {
        val l = line ?: return view(shown.moves.size - 1)
        stopReplay()
        if (l.step > 1) showLine(l.copy(step = l.step - 1)) else showPly(l.start)
    }

    fun stepForward() {
        val l = line ?: return view(shown.moves.size + 1)
        stopReplay()
        if (l.step < l.moves.size) showLine(l.copy(step = l.step + 1))
    }

    /** Whether a new game would throw away moves the player made, or a chat. */
    val newGameLosesWork: Boolean get() = coachEntries.isNotEmpty() || board.moves.any { isStudentMove(it) }

    fun newGame() {
        replaceGame(Game())
        maybeEngineMove()
    }

    /**
     * Replaces the game on the board with [loaded] (from a pasted PGN) and
     * carries on from its last position, with the player as [playAs]. Its
     * moves count as reviewed: the live coach starts with the next one.
     */
    fun loadGame(loaded: Game, playAs: Color) {
        replaceGame(loaded)
        // A changed colour also gets the opponent moving, if it's now its turn.
        if (settings.play.playerColor != playAs) saveSettings(settings.copy(play = settings.play.copy(playerColor = playAs)))
        else maybeEngineMove()
    }

    private fun replaceGame(new: Game) {
        stopCoach()
        closeReview()
        cancelGameJobs()
        pendingReview?.cancel()
        pendingPromotion = null
        gameGeneration++
        game = new
        viewedPly = null
        moveInsights.invalidate()
        moveClasses = emptyMap()
        reviewedPlies = game.moves.size
        session.clear()
        coachEntries.clear()
        scope.launch {
            // Best effort: a missing or crashed engine is already reported through engineStatus.
            for (engine in listOfNotNull(analysisEngine, opponentEngine)) {
                try { engine.newGame() } catch (e: Exception) { if (e is CancellationException) throw e }
            }
        }
        refresh()
        analyseGame()
    }

    /** Not while looking back: it would take back moves that aren't on screen. */
    val canUndo: Boolean get() = !lookingBack && openReviewId == null && board.moves.isNotEmpty()

    /** Takes back the last turn; after a resignation or a pasted game's result, only that, so the game can go on. */
    fun undo() {
        if (!canUndo) return
        cancelGameJobs()
        if (game.ending != null) {
            game.ending = null
            refresh()
            maybeEngineMove()
            return
        }
        // Against the engine, take back the engine's reply too so it's the player's turn again.
        game.undo()?.let { forget(it) }
        if (settings.play.vsEngine && game.sideToMove != settings.play.playerColor) game.undo()?.let { forget(it) }
        // A review still waiting out its delay would cover moves the player just took back.
        pendingReview?.cancel()
        // The player can keep playing while the coach thinks and take back later moves without
        // losing that reply; it stops only when its own position is taken back. A live review
        // covers every move up to when it started, so any undo stops it.
        if (activeCoachPlies > game.moves.size) coachJob?.cancel()
        reviewedPlies = reviewedPlies.coerceAtMost(game.moves.size)
        forgetReviewsBeyond(game.moves.size)
        refresh()
        maybeEngineMove()
    }

    /** Only against the computer, once the player has made a move. */
    val canResign: Boolean
        get() = settings.play.vsEngine && !lookingBack && openReviewId == null && !board.status.isOver && board.moves.any { isStudentMove(it) }

    fun resign() {
        if (!canResign) return
        cancelGameJobs()
        pendingPromotion = null
        game.ending = GameStatus.Decided(settings.play.playerColor.opposite, EndReason.RESIGNATION)
        refresh()
    }

    /**
     * Swaps the player's colour and keeps the game going: the board turns to
     * face the new colour, and the opponent takes over the other side (moving at
     * once if it's now its turn). New Game then starts with this colour.
     */
    fun swapSide() {
        val play = settings.play
        saveSettings(settings.copy(play = play.copy(playerColor = play.playerColor.opposite)))
    }

    /** The game so far as PGN, for the clipboard: with the current opponent, its rating and today's date. */
    fun pgn(): String {
        val play = settings.play
        val computer = play.playerColor.opposite.takeIf { play.vsEngine }
        fun name(color: Color) = if (color == computer) play.opponent.displayName else "Player"
        fun elo(color: Color) = play.elo.takeIf { color == computer }
        return game.pgn(name(Color.WHITE), name(Color.BLACK), LocalDate.now(), elo(Color.WHITE), elo(Color.BLACK))
    }

    /**
     * One turn: the human's move, then (against the computer) the opponent's reply.
     * The board never waits for the coach: a move interrupts a live review in
     * progress and restarts the wait before the next one, which then covers
     * every move since the last finished review.
     */
    private fun playHuman(move: UciMove) {
        val record = game.play(move) ?: return
        playMoveSound()
        interruptLiveReview()
        refresh()
        analyse(record)
        val reply = maybeEngineMove()
        // No auto-review until a model is configured: the empty coach panel explains what's missing.
        if (settings.coach.autoReview && configProblem() == null) scheduleReview(reply)
    }

    /** Cancels the pending live review and the one in flight; their moves roll into the next. */
    private fun interruptLiveReview() {
        pendingReview?.cancel()
        autoReviewEntry?.let { id ->
            interrupted += id
            coachJob?.cancel()
        }
    }

    /**
     * Waits for [reply], then for the review delay, then reviews the moves
     * since the last review. A question being answered finishes first.
     */
    private fun scheduleReview(reply: Deferred<MoveRecord?>?) {
        pendingReview?.cancel()
        val generation = gameGeneration
        pendingReview = scope.launch {
            reply?.await()
            delay((settings.coach.reviewDelaySeconds * 1000).toLong())
            while (true) coachJob?.takeIf { it.isActive }?.join() ?: break
            if (generation == gameGeneration) startLiveReview()
        }
    }

    /** Reviews every move since the last finished review, in one short reply. */
    private fun startLiveReview() {
        val at = board
        val moves = game.moves.drop(reviewedPlies.coerceAtMost(game.moves.size))
        if (moves.none { isStudentMove(it) }) return
        val upTo = game.moves.size
        val title = "Review of " + if (moves.size <= 4) movetext(moves) else "${moves.first().numberedSan} to ${moves.last().numberedSan}"
        coachJob = launchCoach(EntryKind.MOVE_REVIEW, title, live = true, coversPlies = upTo, onDone = { reviewedPlies = maxOf(reviewedPlies, upTo) }) { entryId ->
            update(entryId) { it.copy(status = "Analysing") }
            val insights = moves.map { insightFor(it) }
            val worst = insights.filter { isStudentMove(it.move) }.maxOfOrNull { it.classification }
            update(entryId) { it.copy(classification = worst.takeIf { analyzer.hasEngine }) }
            val brief = brief(at, insights.last().after, null, null, batch = insights, showCurrentLines = false)
            brief to session.reviewBatch(brief, movetext(moves), playerColor(at).displayName, tag = entryId)
        }
    }

    private fun playMoveSound() {
        if (settings.board.moveSound) MoveSound.play()
    }

    private fun isStudentMove(record: MoveRecord) = !settings.play.vsEngine || record.color == settings.play.playerColor

    /** Moves as movetext: `3. Nf3 Nc6 4. Bc4`, or `3... Nc6 4. Bc4` when starting with Black. */
    private fun movetext(moves: List<MoveRecord>) =
        moves.mapIndexed { i, m -> if (m.color == Color.WHITE || i == 0) m.numberedSan else m.san }.joinToString(" ")

    /**
     * Starts the opponent's move when it's the opponent's turn. The returned
     * Deferred lives in the controller's scope, not the coach's, so stopping
     * the coach never stops the opponent from replying.
     */
    private fun maybeEngineMove(): Deferred<MoveRecord?>? {
        val play = settings.play
        if (!play.vsEngine || game.status.isOver || game.sideToMove == play.playerColor) return null
        val chooseMove = opponentMove(play) ?: return null
        val stockfish = opponentEngine
        val generation = gameGeneration
        opponentJob?.cancel()
        engineThinking = true
        return scope.async {
            try {
                val started = System.currentTimeMillis()
                val move = chooseMove(game.position)
                // A tiny pause so the reply doesn't feel instantaneous.
                delay((350 - (System.currentTimeMillis() - started)).coerceAtLeast(0))
                if (generation != gameGeneration || move == null) return@async null
                val record = game.play(move) ?: return@async null
                playMoveSound()
                refresh()
                analyse(record)
                record
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (play.opponent == Opponent.MAIA) {
                    maiaStatus = EngineStatus.Failed("Maia failed: ${e.message}")
                    // Dropped, so that choosing it again starts afresh.
                    maia?.close()
                    maia = null
                } else if (stockfish === opponentEngine) stockfishFailed(failure("Opponent engine failed", e))
                null
            } finally {
                // A cancelled reply finishing late must not clear the flag for the one that replaced it.
                if (opponentJob === coroutineContext[Job]) engineThinking = false
            }
        }.also { opponentJob = it }
    }

    /** How the chosen opponent picks its move; null in free play, or when it isn't running. */
    private fun opponentMove(play: PlaySettings): (suspend (Position) -> UciMove?)? = when (play.opponent) {
        Opponent.STOCKFISH -> opponentEngine?.let { engine ->
            { engine.bestMove(it.fen, SearchLimits(depth = null, movetimeMs = play.engineMovetimeMs), Strength(play.engineElo)) }
        }
        Opponent.MAIA -> maia?.let { maia -> { maia.chooseMove(it, play.maiaElo) } }
        Opponent.FREE_PLAY -> null
    }

    /** Classifies [record] (cheap: positions are cached) and refreshes the current eval. */
    private fun analyse(record: MoveRecord): Job {
        val generation = gameGeneration
        val analysisGeneration = moveInsights.generation
        val used = analyzer
        return scope.launch {
            try {
                val insight = insightFor(record)
                // An invalidation since we started means this came from the old analyzer or settings.
                if (generation != gameGeneration || analysisGeneration != moveInsights.generation) return@launch
                // Nor does a move taken back meanwhile get a mark: it would show on the move that replaces it.
                if (analyzer.hasEngine && game.moves.getOrNull(record.ply) === record) moveClasses = moveClasses + (record.ply to insight.classification)
                if (shown.fen == record.fenAfter) currentInsight = insight.after
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Not when its engine was replaced meanwhile: closing the old one ends its searches like this too.
                if (used === analyzer) stockfishFailed(failure("Analysis failed", e))
            }
        }
    }

    /**
     * Classifies every move, latest first and one at a time, so that in a long
     * game a new move's analysis doesn't queue behind all the old ones.
     */
    private fun analyseGame() {
        gameAnalysis?.cancel()
        val moves = game.moves.toList()
        gameAnalysis = scope.launch {
            // A move taken back meanwhile needs no mark.
            for (record in moves.asReversed()) if (game.moves.getOrNull(record.ply) === record) analyse(record).join()
        }
    }

    private suspend fun insightFor(record: MoveRecord): MoveInsight = moveInsights.get(record) { analyzer.move(it) }

    /**
     * Drops every insight and classification and analyses the game again:
     * after the analyzer or its settings change, the cached ones are stale
     * (engine-less GOOD with no evals, or old depth and thresholds).
     */
    private fun invalidateAnalysis() {
        moveInsights.invalidate()
        moveClasses = emptyMap()
        currentInsight = null
        refreshEval()
        analyseGame()
    }

    private fun refreshEval() {
        val fen = shown.fen
        evalJob?.cancel()
        evalJob = scope.launch {
            runCatching { analyzer.position(fen) }.getOrNull()?.let { if (shown.fen == fen) currentInsight = it }
        }
    }

    private fun forget(record: MoveRecord) {
        moveInsights.remove(record.ply)
        moveClasses = moveClasses - record.ply
    }

    /** Removes reviews of moves that were taken back, from the chat and from the coach's memory. */
    private fun forgetReviewsBeyond(plies: Int) {
        val gone = coachEntries.filter { (it.coversPlies ?: 0) > plies }.map { it.id }.toSet()
        if (gone.isEmpty()) return
        coachEntries.removeAll { it.id in gone }
        session.forget(gone)
    }

    private fun cancelGameJobs() {
        opponentJob?.cancel()
        engineThinking = false
    }

    private fun refresh() {
        scheduleSave()
        board = snapshot()
        refreshShown()
    }

    /** Brings [shown] and its insight in line with the game and [viewedPly]. */
    private fun refreshShown() {
        shown = line?.let { lineSnapshot(it) } ?: viewedPly?.let { snapshotAt(it) } ?: board
        // Analysed positions show their eval at once, so stepping through a game doesn't flicker.
        currentInsight = currentInsight?.takeIf { it.fen == shown.fen } ?: analyzer.cached(shown.fen)
        if (currentInsight == null) refreshEval()
    }

    private fun snapshot() = BoardUi(
        game.position.fen, game.moves.toList(), game.sideToMove, game.status, game.lastMove,
        opening = if (game.moves.isEmpty()) null else Openings.classify(game),
    )

    /** The game as it stood after its first [ply] moves. */
    private fun snapshotAt(ply: Int): BoardUi = snapshotOf(game.moves.take(ply))

    private fun lineSnapshot(line: LineView): BoardUi = snapshotOf(game.moves.take(line.start) + line.moves.take(line.step))

    private fun snapshotOf(moves: List<MoveRecord>): BoardUi {
        val fens = listOf(game.startFen) + moves.map { it.fenAfter }
        val position = Position(fens.last())
        return BoardUi(
            position.fen, moves, position.sideToMove, position.status, moves.lastOrNull(),
            opening = if (moves.isEmpty()) null else Openings.classify(fens),
        )
    }

    // coach: what the player asks for is about the position on screen; live reviews follow the game itself

    /** Whether there's a move for [reviewLastMove] to review. */
    val canReview: Boolean get() = lastPlayerMove(shown) != null

    fun reviewLastMove() {
        val at = shown
        val last = lastPlayerMove(at) ?: return
        // While looking back, moves still waiting for their live review keep waiting.
        val upTo = if (lookingBack) 0 else game.moves.size
        if (!lookingBack) pendingReview?.cancel()
        coachJob = startMoveReview(at, last, replyTo(last, at)) { reviewedPlies = maxOf(reviewedPlies, upTo) }
    }

    fun reviewPosition() {
        if (!lookingBack) pendingReview?.cancel()
        val at = shown
        coachJob = launchCoach(EntryKind.POSITION_REVIEW, "Position review", aboutPlies = at.moves.size) {
            val brief = briefFor(at)
            brief to session.reviewPosition(brief, playerColor(at).displayName)
        }
    }

    fun ask(question: String) {
        val q = question.trim()
        if (q.isEmpty()) return
        coachEntries += CoachEntry(ids.incrementAndGet(), EntryKind.QUESTION, "You", text = q)
        answer(q)
    }

    private fun answer(question: String) {
        // In a review the question is about the moment on screen: the position right after its move.
        val at = openReview?.review?.momentOf(reviewChapter)?.takeIf { line != null || shown.moves.size == it.ply }?.let { snapshotAt(it.ply + 1) } ?: shown
        coachJob = launchCoach(EntryKind.ANSWER, "Coach", aboutPlies = at.moves.size) {
            val brief = briefFor(at)
            brief to session.question(brief, question, playerColor(at).displayName)
        }
    }

    // game review

    /** Whether there's a game to review: the opponent's first move alone isn't one. */
    val canReviewGame: Boolean get() = board.moves.any { isStudentMove(it) }

    /** The finished review of the game as it stands now, if there is one. */
    val currentReview: CoachEntry?
        get() = coachEntries.lastOrNull { it.kind == EntryKind.GAME_REVIEW && it.coversPlies == board.moves.size && !it.retryable && it.review?.finished.let { f -> f == null || f == board.status.isOver } }

    /** Opens the review of the game so far, writing one first if it's new. */
    fun reviewGame() {
        if (!canReviewGame) return
        currentReview?.let { return openReview(it.id) }
        pendingReview?.cancel()
        // An earlier try that failed makes way, and so does one from before the game ended here.
        coachEntries.removeAll { it.kind == EntryKind.GAME_REVIEW && !it.streaming && it.coversPlies == board.moves.size }
        val at = board
        val upTo = at.moves.size
        val title = if (at.status.isOver) "Game Review" else "Review up to ${at.moves.last().numberedSan}"
        coachJob = launchCoach(EntryKind.GAME_REVIEW, title, coversPlies = upTo, onDone = { reviewedPlies = maxOf(reviewedPlies, upTo) }) { entryId ->
            update(entryId) { it.copy(status = "Reading the game") }
            // Right after the start, wait for the engine rather than review without it.
            while (engineStatus is EngineStatus.Starting) delay(50)
            val insights = at.moves.mapIndexed { i, move ->
                update(entryId) { it.copy(status = "Reading move ${i + 1} of $upTo") }
                insightFor(move)
            }
            val play = settings.play
            val student = play.playerColor.takeIf { play.vsEngine }
            val moments = KeyMoments.pick(insights, student, at.status.isOver)
            val review = GameReview.of(insights, moments, play.playerColor, at.status.isOver)
            update(entryId) { it.copy(review = review, status = "Writing the review") }
            // The moments are worth replaying even when there's no model to write about them.
            configProblem()?.let { throw IllegalStateException(it) }
            val brief = briefBuilder.buildGame(GameBriefInput(student, insights, moments, at.status, opponentDescription(), at.opening, playersDescription()))
            brief to session.reviewGame(
                brief,
                span = if (at.status.isOver) "the whole game" else "the game so far, up to ${at.moves.last().numberedSan},",
                outline = ReviewText.outline(review.moments.map { it.title }),
                player = student?.displayName ?: "both sides",
                tag = entryId,
            )
        }
        openReview(coachEntries.last().id)
    }

    /** Shows a game review in place of the chat, from its start. */
    fun openReview(id: Long) {
        if (coachEntries.none { it.id == id && it.kind == EntryKind.GAME_REVIEW }) return
        openReviewId = id
        showChapter(0)
    }

    /** Back to the chat, and to the game as it stands. */
    fun closeReview() {
        if (openReviewId == null) return
        openReviewId = null
        view(game.moves.size)
    }

    /** Opens a part of the review, with the position it's about on the board. */
    fun showChapter(chapter: Int) {
        val entry = openReview ?: return
        val review = entry.review
        val target = chapter.coerceIn(0, (review?.chapterCount ?: 1) - 1)
        view(review?.plyOf(target) ?: 0)
        reviewChapter = target
    }

    /** Plays the moves one by one up to the next moment; while a better line is shown, plays that. */
    fun toggleReplay() {
        if (replaying) return stopReplay()
        val end = openReview?.review?.plies ?: return
        val l = line
        if (l != null && l.step >= l.moves.size) showLine(l.copy(step = 1))
        else if (l == null && shown.moves.size >= end) showChapter(0)
        replaying = true
        replayJob = scope.launch {
            while (true) {
                delay(REPLAY_STEP_MS)
                val review = openReview?.review ?: break
                val showing = line
                if (showing != null) {
                    if (showing.step < showing.moves.size) showLine(showing.copy(step = showing.step + 1))
                    playMoveSound()
                    if (showing.step + 1 >= showing.moves.size) break
                } else {
                    val next = shown.moves.size + 1
                    if (next > review.plies) break
                    showPly(next)
                    playMoveSound()
                    if (next == review.plies) reviewChapter = review.chapterCount - 1
                    if (next == review.plies || review.moments.any { it.ply == next }) break
                }
            }
            replaying = false
        }
    }

    private fun stopReplay() {
        replayJob?.cancel()
        replaying = false
    }

    /** Plays the engine's better line for a moment on the board, or goes back to the game. */
    fun toggleBetterLine() {
        val moment = openReview?.review?.momentOf(reviewChapter) ?: return
        if (line != null) return view(moment.ply)
        val before = snapshotAt(moment.ply)
        val game = Game(before.fen)
        for (uci in moment.better) if (game.play(uci) == null) break
        val moves = game.moves.map { it.copy(ply = moment.ply + it.ply) }
        if (moves.isEmpty()) return
        stopReplay()
        viewedPly = moment.ply
        showLine(LineView(moment.ply, moves, step = 1))
        if (moves.size > 1) toggleReplay()
    }

    private fun showLine(new: LineView) {
        line = new
        refreshShown()
    }

    /** At a moment of the review: its move, and the better one if there was one. */
    val boardArrows: List<BoardArrow>
        get() {
            val moment = momentOnBoard ?: return emptyList()
            return listOfNotNull(
                board.moves.getOrNull(moment.ply)?.let { BoardArrow(it.move, BoardArrow.Kind.PLAYED) },
                moment.better.firstOrNull()?.let { BoardArrow(UciMove.parse(it), BoardArrow.Kind.BETTER) },
            )
        }

    /** The review's moment whose position, from before its move, is on the board. */
    val momentOnBoard: ReviewMoment?
        get() = openReview?.review?.momentOf(reviewChapter)?.takeIf { line == null && shown.moves.size == it.ply }

    /**
     * Asks again for a reply that failed, was stopped or was cut off: the
     * entry is replaced by a fresh one for the position on screen now.
     */
    fun retry(id: Long) {
        val index = coachEntries.indexOfFirst { it.id == id }
        val entry = coachEntries.getOrNull(index) ?: return
        if (!entry.retryable || coachBusy) return
        // Moves not yet reviewed are what a move review was about; otherwise review the last move again.
        val unreviewed = !lookingBack && game.moves.drop(reviewedPlies.coerceAtMost(game.moves.size)).any { isStudentMove(it) }
        // At the start position there's no move to review: keep the entry rather than lose it.
        if (entry.kind == EntryKind.MOVE_REVIEW && !unreviewed && !canReview) return
        coachEntries.removeAt(index)
        when (entry.kind) {
            EntryKind.ANSWER -> coachEntries.getOrNull(index - 1)?.takeIf { it.kind == EntryKind.QUESTION }?.let { answer(it.text) }
            EntryKind.POSITION_REVIEW -> reviewPosition()
            EntryKind.GAME_REVIEW -> reviewGame()
            EntryKind.MOVE_REVIEW ->
                if (unreviewed) {
                    pendingReview?.cancel()
                    startLiveReview()
                } else reviewLastMove()
            EntryKind.QUESTION -> {}
        }
    }

    fun stopCoach() {
        pendingReview?.cancel()
        coachJob?.cancel()
    }

    fun clearChat() {
        stopCoach()
        closeReview()
        session.clear()
        coachEntries.clear()
        scheduleSave()
    }

    /** Reviews [record] together with the opponent's [reply], if there is one, as the game stood [at] that point. */
    private fun startMoveReview(at: BoardUi, record: MoveRecord, reply: MoveRecord?, onDone: () -> Unit): Job =
        launchCoach(EntryKind.MOVE_REVIEW, "Review of ${record.numberedSan}", coversPlies = record.ply + 1, onDone = onDone) { entryId ->
            update(entryId) {
                it.copy(
                    title = if (reply != null) "Review of ${record.numberedSan} ${if (reply.color == Color.BLACK) reply.san else reply.numberedSan}" else it.title,
                    status = "Analysing",
                )
            }
            val insight = insightFor(record)
            val replyInsight = reply?.let { insightFor(it) }
            update(entryId) { it.copy(classification = insight.classification.takeIf { analyzer.hasEngine }) }
            val brief = brief(at, replyInsight?.after ?: insight.after, insight, replyInsight)
            brief to session.reviewMove(brief, record.numberedSan, record.color.displayName, reply?.numberedSan, tag = entryId)
        }

    /**
     * Runs one coach turn into a new entry. [prepare] computes the brief and
     * returns the stream; anything it throws lands in the entry as an error.
     * [onDone] runs only when the reply finishes. A [live] review is the one
     * the student's next move interrupts. [aboutPlies] is how far into the
     * game the turn looks: undoing past that stops it.
     */
    @OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)
    private fun launchCoach(
        kind: EntryKind,
        title: String,
        live: Boolean = false,
        coversPlies: Int? = null,
        aboutPlies: Int = coversPlies ?: game.moves.size,
        onDone: () -> Unit = {},
        prepare: suspend (entryId: Long) -> Pair<String, kotlinx.coroutines.flow.Flow<LlmEvent>>,
    ): Job {
        // A live review cut short by another turn counts as interrupted: its moves go to the next review.
        autoReviewEntry?.let { interrupted += it }
        coachJob?.cancel()
        val id = ids.incrementAndGet()
        coachEntries += CoachEntry(id, kind, title, streaming = true, coversPlies = coversPlies)
        activeCoachEntry = id
        activeCoachPlies = aboutPlies
        autoReviewEntry = if (live) id else null
        coachBusy = true
        // Atomic: stopped before it gets to run, it must still run its cleanup, or the coach would stay busy.
        return scope.launch(start = CoroutineStart.ATOMIC) {
            val text = StringBuilder()
            val reasoning = StringBuilder()
            val started = System.currentTimeMillis()
            var prepared = 0L
            var firstToken = 0L
            var firstText = 0L
            fun timing(): String {
                fun at(t: Long) = "%.1fs".format(java.util.Locale.ROOT, (t - started) / 1000.0)
                return listOfNotNull(
                    "analysis ${at(prepared)}",
                    firstToken.takeIf { it > 0 }?.let { "first token ${at(it)}" },
                    firstText.takeIf { it > 0 && it != firstToken }?.let { "text ${at(it)}" },
                    "done ${at(System.currentTimeMillis())}",
                ).joinToString(", ")
            }
            try {
                // A game review checks this itself, once it has found its moments.
                if (kind != EntryKind.GAME_REVIEW) configProblem()?.let { throw IllegalStateException(it) }
                val (brief, flow) = prepare(id)
                prepared = System.currentTimeMillis()
                update(id) { it.copy(prompt = brief, status = "Thinking") }
                flow.collect { event ->
                    if ((event is LlmEvent.Text || event is LlmEvent.Reasoning) && firstToken == 0L) firstToken = System.currentTimeMillis()
                    when (event) {
                        is LlmEvent.Text -> {
                            if (firstText == 0L) firstText = System.currentTimeMillis()
                            text.append(event.delta); update(id) { it.copy(text = text.toString(), status = null) }
                        }
                        is LlmEvent.Reasoning -> { reasoning.append(event.delta); update(id) { it.copy(reasoning = reasoning.toString()) } }
                        is LlmEvent.Notice -> update(id) { it.copy(notices = it.notices + event.message) }
                        is LlmEvent.UsageReport -> update(id) {
                            it.copy(usage = "${event.usage.promptTokens} tokens in, ${event.usage.completionTokens} out" +
                                (event.usage.cachedTokens?.takeIf { c -> c > 0 }?.let { c -> ", $c cached" } ?: ""))
                        }
                        is LlmEvent.Finished -> if (event.truncated) update(id) { it.copy(notices = it.notices + TRUNCATED_REPLY_NOTICE) }
                    }
                }
                update(id) { it.copy(streaming = false, status = null, timing = timing()) }
                onDone()
            } catch (e: CancellationException) {
                when {
                    id !in interrupted -> update(id) { it.copy(streaming = false, status = null, notices = it.notices + "Stopped.", retryable = true) }
                    // Nothing said yet: drop the card, the next review covers these moves.
                    text.isEmpty() -> coachEntries.removeAll { it.id == id }
                    else -> update(id) { it.copy(streaming = false, status = null, notices = it.notices + "Interrupted by your next move; the next review covers these moves too.") }
                }
                throw e
            } catch (e: Exception) {
                update(id) { it.copy(streaming = false, status = null, error = e.message ?: e.toString(), retryable = true) }
            } finally {
                scheduleSave()
                interrupted -= id
                if (autoReviewEntry == id) autoReviewEntry = null
                // Only the newest turn may clear the busy flag: a cancelled older one finishing late must not.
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

    private fun lastPlayerMove(at: BoardUi): MoveRecord? =
        at.moves.lastOrNull { !settings.play.vsEngine || it.color == settings.play.playerColor }

    /** The opponent's move right after [record], when it has been played and we're playing the engine. */
    private fun replyTo(record: MoveRecord, at: BoardUi): MoveRecord? =
        if (settings.play.vsEngine) at.moves.getOrNull(record.ply + 1) else null

    /** Brief for questions and position reviews: the position [at] hand, plus the student's last move before it and its reply. */
    private suspend fun briefFor(at: BoardUi): String {
        val last = lastPlayerMove(at)
        val insight = last?.let { insightFor(it) }
        val reply = last?.let { replyTo(it, at) }?.let { insightFor(it) }
        return brief(at, analyzer.position(at.fen), insight, reply)
    }

    private fun brief(
        at: BoardUi,
        current: PositionInsight,
        reviewed: MoveInsight?,
        reply: MoveInsight?,
        batch: List<MoveInsight> = emptyList(),
        showCurrentLines: Boolean = true,
    ): String {
        val player = reviewed?.move?.color ?: playerColor(at)
        return briefBuilder.build(
            BriefInput(player, at.moves, game.startFen, current, reviewed, reply, opponentDescription(), batch, showCurrentLines, opening = at.opening, gameStatus = at.status, players = playersDescription()),
        )
    }

    /** A player of a pasted game: `Alice (1700)`; null when the PGN didn't say. */
    private fun GameSource.player(color: Color): String? = name(color)?.let { name -> name + (elo(color)?.let { " ($it)" } ?: "") }

    /** Who played a pasted game, for the coach; null for a game played here. */
    private fun playersDescription(): String? {
        val source = game.source?.takeIf { it.plies > 0 } ?: return null
        return "This game was pasted in." + Color.entries.mapNotNull { c -> source.player(c)?.let { " ${c.displayName}: $it." } }.joinToString("")
    }

    /** Who the opponent is and how it plays, for the coach; null in free play. */
    private fun opponentDescription(): String? {
        val computer = computerDescription() ?: return null
        val source = game.source?.takeIf { it.plies > 0 } ?: return computer
        val person = source.player(settings.play.playerColor.opposite)
        if (game.moves.size <= source.plies) return person ?: "not known, as the PGN didn't name the players"
        return "$computer. It took over after ${game.moves[source.plies - 1].numberedSan}; the moves up to there were played by ${person ?: "someone else"}"
    }

    /** The app's own opponent; null in free play. */
    private fun computerDescription(): String? {
        val play = settings.play
        return when (play.opponent) {
            Opponent.STOCKFISH -> "Stockfish limited to about ${play.engineElo} Elo, so it can make weaker moves on purpose"
            Opponent.MAIA -> "Maia, a neural network trained on people's games, playing like a person rated about ${play.maiaElo}. " +
                "Its mistakes are the natural ones people of that rating make, not weaker moves on purpose"
            Opponent.FREE_PLAY -> null
        }
    }

    /** Why the coach can't be asked yet, in words for the user. */
    fun configProblem(): String? {
        val kind = settings.provider.active
        val profile = settings.activeProfile
        return when {
            profile.model.isBlank() -> "No model selected. Pick one in Settings, Provider tab."
            kind.apiKeyRequired && profile.apiKey.isBlank() && store.keysUnreadable ->
                "Couldn't read the saved API key. Restart the app, or enter the key again in Settings, Provider tab."
            kind.apiKeyRequired && store.resolveKey(profile.apiKey).isBlank() -> "No API key for ${kind.displayName}. Add one in Settings, Provider tab."
            else -> null
        }
    }

    // settings & engines

    fun saveSettings(new: AppSettings) {
        val old = settings
        settings = store.save(new)
        coaches = prompts.coaches()
        applyNonEngineSettings(settings)
        // Turning auto-review off drops a review still waiting out its delay; one already streaming finishes.
        if (old.coach.autoReview && !settings.coach.autoReview) pendingReview?.cancel()
        if (old.engine.copy(depth = 0, movetimeMs = 0, multiPv = 0) != settings.engine.copy(depth = 0, movetimeMs = 0, multiPv = 0)) {
            startEngines()
        } else {
            if (old.engine != settings.engine) analyzer.clearCache()
            // Thresholds count too: they change classifications, not positions, so that re-run is cheap.
            if (analysisSettings(old) != analysisSettings(settings)) invalidateAnalysis()
            else if (old.engine != settings.engine) refreshEval()
        }
        if (settings.play.opponent == Opponent.MAIA) loadMaia()
        if (old.play.playerColor != settings.play.playerColor || old.play.opponent != settings.play.opponent) {
            // A reply in progress was from the old opponent, or for the side it no longer plays: drop it and start over.
            cancelGameJobs()
            maybeEngineMove()
        } else if (old.play != settings.play && !engineThinking) {
            maybeEngineMove()
        }
    }

    fun selectPersona(name: String) = saveSettings(settings.copy(coach = settings.coach.copy(systemPrompt = name)))

    fun setAutoReview(on: Boolean) = saveSettings(settings.copy(coach = settings.coach.copy(autoReview = on)))

    fun reloadPrompts() {
        session.prompts = prompts.load(settings.coach.systemPrompt)
        coaches = prompts.coaches()
        dropStalePersona()
    }

    fun coachText(name: String): String? = runCatching { prompts.coachText(name) }.getOrNull()

    val newCoachText: String get() = prompts.starterText()

    /**
     * Saves a coach (see [PromptLibrary.saveCoach]) and returns what's wrong, in words for
     * the user, or null. A new coach is selected; the one in use stays so when renamed,
     * and its new text applies from the next message.
     */
    fun saveCoach(original: String?, name: String, text: String): String? {
        prompts.nameProblem(name, original)?.let { return it }
        if (text.isBlank()) return "Write some instructions."
        val select = original == null || original == settings.coach.systemPrompt
        val saved = runCatching { prompts.saveCoach(original, name, text) }
        if (saved.isFailure) {
            reloadPrompts()
            return "Couldn't save the coach. Check that there's free space and try again."
        }
        if (select) selectPersona(name) else reloadPrompts()
        return null
    }

    /** Deletes a custom coach; the default takes over if it was in use. Returns what went wrong, or null. */
    fun deleteCoach(name: String): String? {
        val done = runCatching { prompts.deleteCoach(name) }
        reloadPrompts()
        return if (done.isSuccess) null else "Couldn't delete $name. Try again."
    }

    /** Puts a built-in coach back to its original text. Returns what went wrong, or null. */
    fun resetCoach(name: String): String? {
        val done = runCatching { prompts.resetCoach(name) }
        reloadPrompts()
        return if (done.isSuccess) null else "Couldn't reset $name. Try again."
    }

    /** A retired or deleted persona falls back to the default, so the header matches what load() uses. */
    private fun dropStalePersona() {
        if (settings.coach.systemPrompt !in personas) selectPersona(PromptLibrary.DEFAULT_SYSTEM.first())
    }

    fun listModels(onResult: (Result<List<String>>) -> Unit, draft: AppSettings) {
        scope.launch {
            onResult(runCatching { createProvider(draft).listModels().map { it.id } })
        }
    }

    val keysEncrypted: Boolean get() = store.keysEncrypted
    val promptsDir get() = File(homeDir, "prompts")
    val enginesDir get() = File(homeDir, "engines").apply { mkdirs() }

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
        val start = ++engineStarts
        val engineSettings = settings.engine
        engineStatus = EngineStatus.Starting
        val oldA = analysisEngine
        val oldO = opponentEngine
        analysisEngine = null
        opponentEngine = null
        analyzer = Analyzer(null, analysisSettings(settings))
        scope.launch(Dispatchers.IO) { oldA?.close(); oldO?.close() }
        scope.launch {
            val file = findEngine(engineSettings)
            if (file == null) {
                engineStatus = EngineStatus.Missing(engineMissingMessage)
                invalidateAnalysis()
                return@launch
            }
            val started = mutableListOf<UciEngine>()
            fun closeStarted() { scope.launch(Dispatchers.IO) { started.forEach { it.close() } } }
            try {
                val options = EngineOptions(engineSettings.threads, engineSettings.hashMb)
                val a = UciEngine.start(file.absolutePath, options).also { started += it }
                val o = UciEngine.start(file.absolutePath, EngineOptions(threads = 1, hashMb = 32)).also { started += it }
                if (start != engineStarts) return@launch closeStarted()
                analysisEngine = a
                opponentEngine = o
                analyzer = Analyzer(a, analysisSettings(settings))
                engineStatus = EngineStatus.Ready(a.name)
                watch(a)
                watch(o)
                invalidateAnalysis()
                // Maia doesn't wait for Stockfish: it may be thinking already.
                if (settings.play.opponent == Opponent.STOCKFISH) maybeEngineMove()
            } catch (e: Exception) {
                closeStarted()
                if (start != engineStarts) return@launch
                engineStatus = EngineStatus.Failed(e.message ?: "Engine failed to start")
                // The engine-less analyzer stays: insights from the previous engine no longer apply.
                invalidateAnalysis()
            }
        }
    }

    /** Notices when [engine] crashes or is given up on, also while nobody is waiting for it. */
    private fun watch(engine: UciEngine) = scope.launch {
        val message = engine.awaitExit()
        // One closed on purpose was let go of first.
        if (engine === analysisEngine || engine === opponentEngine) stockfishFailed(message)
    }

    private fun failure(what: String, e: Exception) = (e as? EngineException)?.message ?: "$what: ${e.message}"

    /** Lets go of both Stockfish processes and carries on without, until [restartEngine]. */
    private fun stockfishFailed(message: String) {
        val engines = listOfNotNull(analysisEngine, opponentEngine)
        analysisEngine = null
        opponentEngine = null
        scope.launch(Dispatchers.IO) { engines.forEach { it.close() } }
        analyzer = Analyzer(null, analysisSettings(settings))
        engineStatus = EngineStatus.Failed(message)
        invalidateAnalysis()
    }

    /** Starts again whatever failed. The opponent then makes its move if it's its turn. */
    fun restartEngine() {
        if (engineStatus is EngineStatus.Failed) startEngines()
        if (settings.play.opponent == Opponent.MAIA && maiaStatus is EngineStatus.Failed) loadMaia()
    }

    /** Gets Maia ready to play, unless it already is. A failed load is tried again the next time. */
    private fun loadMaia() {
        if (maia != null || maiaLoading?.isActive == true) return
        maiaStatus = EngineStatus.Starting
        maiaLoading = scope.launch {
            try {
                maia = MaiaPlayer.load()
                maiaStatus = EngineStatus.Ready("Maia")
                if (settings.play.opponent == Opponent.MAIA) maybeEngineMove()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                maiaStatus = EngineStatus.Missing("Maia couldn't start: ${e.message}")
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
            reasoningEffort = s.generation.reasoningEffort.effort,
        ),
        historyMessages = s.coach.historyMessages,
    )

    private fun createProvider(s: AppSettings): LlmProvider {
        val kind = s.provider.active
        val profile = s.provider.profile(kind)
        return OpenAiCompatibleProvider(ProviderConfig(kind, profile.baseUrl, store.resolveKey(profile.apiKey)), http)
    }

    // keeping the session

    private var saveJob: Job? = null

    /** Saves the game and chat shortly; changes in quick succession are saved together. */
    private fun scheduleSave() {
        if (sessionFile == null) return
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(800)
            val text = encodeSession()
            withContext(Dispatchers.IO) { runCatching { SessionStore.write(sessionFile, text) } }
        }
    }

    /** Saves the game and chat now. */
    fun saveSession() {
        val file = sessionFile ?: return
        saveJob?.cancel()
        runCatching { SessionStore.write(file, encodeSession()) }
    }

    private fun encodeSession() = SessionStore.encode(game, reviewedPlies, coachEntries.toList(), session.taggedHistory)

    private fun restoreSession() {
        val file = sessionFile?.takeIf { it.isFile } ?: return
        val saved = SessionStore.decode(file.readText()) ?: return
        game = SessionStore.game(saved)
        reviewedPlies = saved.reviewedPlies.coerceIn(0, game.moves.size)
        val entries = SessionStore.entries(saved)
        coachEntries.clear()
        coachEntries += entries
        val history = SessionStore.history(saved)
        session.restore(history)
        ids.set(maxOf(entries.maxOfOrNull { it.id } ?: 0, history.maxOfOrNull { it.first ?: 0 } ?: 0))
        board = snapshot()
        shown = board
    }

    /** The app left the screen: save now, as the system may end it at any moment from here. */
    fun onBackground() = saveSession()

    /** The app is back on screen: restart Stockfish if the system ended it meanwhile. */
    fun onForeground() {
        val engines = listOfNotNull(analysisEngine, opponentEngine)
        if (engineStatus is EngineStatus.Failed || engines.any { !it.isAlive }) startEngines()
    }

    fun shutdown() {
        scope.cancel()
        analysisEngine?.close()
        opponentEngine?.close()
        maia?.close()
        http.close()
    }

    private companion object {
        /** The pace of a replay: time to take in each move. */
        const val REPLAY_STEP_MS = 950L
    }
}
