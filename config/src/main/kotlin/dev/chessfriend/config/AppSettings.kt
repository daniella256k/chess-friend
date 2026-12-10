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
    /** Null = don't send; the model's default applies. */
    val reasoningEffort: ReasoningEffort? = null,
)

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
    /** Keep the board locked from the student's move until the coach has finished answering. */
    val lockBoardWhileCoaching: Boolean = true,
    val historyPositions: Int = 3,
    val includeEngineLines: Boolean = true,
    val includeBoards: Boolean = true,
    /** Earlier chat messages sent with each request. */
    val historyMessages: Int = 8,
    val inaccuracyThreshold: Double = 10.0,
    val mistakeThreshold: Double = 20.0,
    val blunderThreshold: Double = 30.0,
)

@Serializable
data class PlaySettings(
    /** When true, the engine plays the other side. */
    val vsEngine: Boolean = true,
    val playerColor: Color = Color.WHITE,
    val engineElo: Int = 1500,
    val engineMovetimeMs: Long = 400,
)

@Serializable
data class BoardSettings(
    val showCoordinates: Boolean = true,
    val showLegalMoves: Boolean = true,
    val showEvalBar: Boolean = true,
)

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
    ),
    play = play.copy(
        engineElo = play.engineElo.coerceIn(100, 3500),
        engineMovetimeMs = play.engineMovetimeMs.coerceIn(50, 60_000),
    ),
    provider = provider.copy(
        profiles = ProviderKind.entries.associateWith { kind ->
            val p = provider.profile(kind)
            p.copy(baseUrl = p.baseUrl.ifBlank { kind.defaultBaseUrl }.trim(), model = p.model.trim(), apiKey = p.apiKey.trim())
        },
    ),
)
