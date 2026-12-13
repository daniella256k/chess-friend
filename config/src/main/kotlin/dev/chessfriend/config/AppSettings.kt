package dev.chessfriend.config

import dev.chessfriend.core.Color
import dev.chessfriend.llm.ProviderKind
import dev.chessfriend.llm.ReasoningEffort
import kotlinx.serialization.Serializable

/**
 * Everything the user can tune, with defaults for all of it. Stored as
 * `settings.json`; fields missing from an older file take their defaults, and
 * unknown fields are ignored, so adding a setting never breaks a config.
 */
@Serializable
data class AppSettings(
    val provider: ProviderSettings = ProviderSettings(),
    val generation: GenerationSettings = GenerationSettings(),
    val engine: EngineSettings = EngineSettings(),
    val coach: CoachPrefs = CoachPrefs(),
    val play: PlaySettings = PlaySettings(),
    val board: BoardSettings = BoardSettings(),
    val window: WindowSettings = WindowSettings(),
) {
    val activeProfile: ProviderProfile get() = provider.profile(provider.active)
}

@Serializable
data class ProviderSettings(
    val active: ProviderKind = ProviderKind.OPENROUTER,
    val profiles: Map<ProviderKind, ProviderProfile> = ProviderKind.entries.associateWith { ProviderProfile(it.defaultBaseUrl) },
    /** Starred model ids for quick switching. */
    val favoriteModels: List<String> = emptyList(),
) {
    fun profile(kind: ProviderKind): ProviderProfile = profiles[kind] ?: ProviderProfile(kind.defaultBaseUrl)

    fun withProfile(kind: ProviderKind, profile: ProviderProfile) = copy(profiles = profiles + (kind to profile))
}

@Serializable
data class ProviderProfile(
    val baseUrl: String,
    /** A key, or `${env:NAME}` to read it from the environment. Saved encrypted when possible. */
    val apiKey: String = "",
    val model: String = "",
)

/** Optional request settings: each is only sent when enabled (red-ledger's rule). */
@Serializable
data class GenerationSettings(
    val temperatureEnabled: Boolean = false,
    val temperature: Double = 0.7,
    val maxTokensEnabled: Boolean = false,
    val maxTokens: Int = 4096,
    /**
     * Low by default: the brief already carries Stockfish's analysis, so the
     * model only needs to explain it, not work it out.
     */
    val reasoningEffort: ReasoningSetting = ReasoningSetting.LOW,
)

/**
 * The reasoning effort as saved. "Not sent" is a value of its own rather than
 * null, because the settings file leaves nulls out and a missing field would
 * load as the default (low) after a restart. The other names match
 * [ReasoningEffort], so files saved before this existed still load.
 */
@Serializable
enum class ReasoningSetting(val effort: ReasoningEffort?) {
    MODEL_DEFAULT(null),
    NONE(ReasoningEffort.NONE),
    MINIMAL(ReasoningEffort.MINIMAL),
    LOW(ReasoningEffort.LOW),
    MEDIUM(ReasoningEffort.MEDIUM),
    HIGH(ReasoningEffort.HIGH),
}

@Serializable
data class EngineSettings(
    /** Blank = look for stockfish in the app's engines folder and on PATH. */
    val path: String = "",
    val threads: Int = 2,
    val hashMb: Int = 128,
    val depth: Int = 16,
    /** Used instead of depth when > 0. */
    val movetimeMs: Long = 0,
    val multiPv: Int = 3,
)

@Serializable
data class CoachPrefs(
    /** File name (without .md) in prompts/system. */
    val systemPrompt: String = "coach",
    /** Review each of the student's moves automatically (with the engine's reply, when playing the engine). */
    val autoReview: Boolean = true,
    /**
     * Seconds of quiet after the opponent's reply before the coach reviews
     * the moves since its last review. Moving again restarts the wait, so
     * quick moves are reviewed together. 0 = review at once.
     */
    val reviewDelaySeconds: Double = 3.0,
    val historyPositions: Int = 3,
    val includeEngineLines: Boolean = true,
    val includeBoards: Boolean = true,
    /** Earlier chat messages sent with each request. */
    val historyMessages: Int = 8,
    val inaccuracyThreshold: Double = 10.0,
    val mistakeThreshold: Double = 20.0,
    val blunderThreshold: Double = 30.0,
)

/** Who plays the other side. Analysis always comes from Stockfish, whoever plays. */
@Serializable
enum class Opponent(val displayName: String, /** The ratings the UI offers. */ val eloRange: IntRange) {
    /** Its limited-strength mode goes down to 1320. */
    STOCKFISH("Stockfish", 1320..3190),
    /** Plays like a person of the chosen rating. */
    MAIA("Maia", 600..2600),
    /** Nobody: the player moves both sides. Shows Stockfish's rating, greyed out. */
    FREE_PLAY("Free Play", 1320..3190),
}

@Serializable
data class PlaySettings(
    val opponent: Opponent = Opponent.STOCKFISH,
    val playerColor: Color = Color.WHITE,
    /** Stockfish's rating; Maia has its own, as their ranges differ. */
    val engineElo: Int = 1500,
    val maiaElo: Int = 1500,
    /** Stockfish only: Maia doesn't search, so it always moves at once. */
    val engineMovetimeMs: Long = 400,
) {
    /** True when the computer plays the other side. */
    val vsEngine: Boolean get() = opponent != Opponent.FREE_PLAY

    /** The current opponent's rating. */
    val elo: Int get() = if (opponent == Opponent.MAIA) maiaElo else engineElo

    /** Sets the current opponent's rating, within its range. */
    fun withElo(elo: Int): PlaySettings = elo.coerceIn(opponent.eloRange).let {
        if (opponent == Opponent.MAIA) copy(maiaElo = it) else copy(engineElo = it)
    }
}

@Serializable
data class BoardSettings(
    val showCoordinates: Boolean = true,
    val showLegalMoves: Boolean = true,
    val showEvalBar: Boolean = true,
    /** A short sound as each move lands, the player's and the engine's. */
    val moveSound: Boolean = true,
)

/**
 * The main window's size at launch, in dp (pixels at 100% display scaling),
 * frame and title bar included. Shrunk to fit a smaller screen.
 */
@Serializable
data class WindowSettings(
    val startWidth: Int = 1440,
    val startHeight: Int = 810,
) {
    companion object {
        /** The window's minimum size; a start size below it is raised to it. */
        const val MIN_WIDTH = 900
        const val MIN_HEIGHT = 600
    }
}

/** Clamps numbers into sane ranges, so a hand-edited file can't break the app. */
fun AppSettings.sanitized(): AppSettings = copy(
    generation = generation.copy(
        temperature = generation.temperature.coerceIn(0.0, 2.0),
        maxTokens = generation.maxTokens.coerceIn(16, 1_000_000),
    ),
    engine = engine.copy(
        threads = engine.threads.coerceIn(1, 256),
        hashMb = engine.hashMb.coerceIn(1, 65_536),
        depth = engine.depth.coerceIn(1, 60),
        movetimeMs = engine.movetimeMs.coerceIn(0, 600_000),
        multiPv = engine.multiPv.coerceIn(1, 10),
    ),
    coach = coach.copy(
        historyPositions = coach.historyPositions.coerceIn(0, 20),
        historyMessages = coach.historyMessages.coerceIn(0, 100),
        reviewDelaySeconds = coach.reviewDelaySeconds.coerceIn(0.0, 30.0),
    ),
    play = play.copy(
        engineElo = play.engineElo.coerceIn(100, 3500),
        maiaElo = play.maiaElo.coerceIn(Opponent.MAIA.eloRange),
        engineMovetimeMs = play.engineMovetimeMs.coerceIn(50, 60_000),
    ),
    window = window.copy(
        startWidth = window.startWidth.coerceIn(WindowSettings.MIN_WIDTH, 10_000),
        startHeight = window.startHeight.coerceIn(WindowSettings.MIN_HEIGHT, 10_000),
    ),
    provider = provider.copy(
        profiles = ProviderKind.entries.associateWith { kind ->
            val p = provider.profile(kind)
            p.copy(baseUrl = p.baseUrl.ifBlank { kind.defaultBaseUrl }.trim(), model = p.model.trim(), apiKey = p.apiKey.trim())
        },
    ),
)
