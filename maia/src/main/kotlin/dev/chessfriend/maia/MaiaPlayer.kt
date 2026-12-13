package dev.chessfriend.maia

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import dev.chessfriend.core.Position
import dev.chessfriend.core.UciMove
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.random.Random

/** A legal move and how likely a person is to play it. */
data class HumanMove(val move: UciMove, val probability: Double)

class MaiaException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Maia-3, a neural network that predicts which move a person of a given rating
 * would play. It only plays: it doesn't search, and evaluations stay with the
 * UCI engine.
 *
 * It sees the position alone, not the moves before it, so it can't tell that a
 * position is repeating.
 */
class MaiaPlayer private constructor(
    private val environment: OrtEnvironment,
    private val session: OrtSession,
    private val random: Random,
) : AutoCloseable {
    private var closed = false

    /**
     * A move as a person rated [elo] might choose it: drawn at random by
     * likelihood, so games vary, from the likeliest moves that together make
     * up [LIKELY_SHARE]. Null when there is no legal move.
     */
    suspend fun chooseMove(position: Position, elo: Int): UciMove? = pick(predict(position, elo), random)

    /** Every legal move with its likelihood at [elo], likeliest first. */
    suspend fun predict(position: Position, elo: Int): List<HumanMove> = withContext(Dispatchers.Default) {
        val legal = position.legalMoves()
        if (legal.isEmpty()) return@withContext emptyList()
        val logits = run(MaiaEncoding.board(position), elo.toFloat())
        val scores = legal.map { logits[MaiaEncoding.moveIndex(it, position.sideToMove)].toDouble() }
        // Softmax over the legal moves only.
        val top = scores.max()
        val weights = scores.map { exp(it - top) }
        val total = weights.sum()
        legal.mapIndexed { i, move -> HumanMove(move, weights[i] / total) }.sortedByDescending { it.probability }
    }

    /** Locked, so [close] can't free the network while it runs. */
    @Synchronized
    private fun run(board: FloatArray, elo: Float): FloatArray {
        if (closed) throw MaiaException("Maia was closed")
        val boardShape = longArrayOf(1, MaiaEncoding.SQUARES.toLong(), MaiaEncoding.CHANNELS.toLong())
        OnnxTensor.createTensor(environment, FloatBuffer.wrap(board), boardShape).use { tokens ->
            // Both players get the same rating, as the official engine's Elo option does.
            OnnxTensor.createTensor(environment, FloatBuffer.wrap(floatArrayOf(elo)), longArrayOf(1)).use { rating ->
                session.run(mapOf("tokens" to tokens, "elo_self" to rating, "elo_oppo" to rating), setOf("logits_move")).use { result ->
                    return FloatArray(MaiaEncoding.MOVES).also { (result[0] as OnnxTensor).floatBuffer.get(it) }
                }
            }
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        session.close()
    }

    companion object {
        /** Leaves out the long tail of very unlikely moves, which would otherwise turn up every few games. */
        const val LIKELY_SHARE = 0.95

        /** Loads the bundled network, which takes a moment. */
        suspend fun load(random: Random = Random.Default): MaiaPlayer = withContext(Dispatchers.IO) {
            try {
                val model = MaiaPlayer::class.java.getResourceAsStream("/maia/maia3-5m.onnx")?.use { it.readBytes() }
                    ?: throw MaiaException("its network is missing from this build")
                val environment = OrtEnvironment.getEnvironment()
                // Windows builds of ONNX Runtime can report usage to Microsoft.
                environment.setTelemetry(false)
                val session = OrtSession.SessionOptions().use { options ->
                    options.setIntraOpNumThreads(1)
                    environment.createSession(model, options)
                }
                MaiaPlayer(environment, session, random)
            } catch (e: MaiaException) {
                throw e
            } catch (e: Exception) {
                throw MaiaException(e.message ?: e.toString(), e)
            } catch (e: LinkageError) {
                // The native library doesn't run on this system.
                throw MaiaException(e.message ?: e.toString(), e)
            }
        }

        /** Draws one of [moves] (likeliest first) from the top [LIKELY_SHARE]. */
        internal fun pick(moves: List<HumanMove>, random: Random): UciMove? {
            if (moves.isEmpty()) return null
            var share = 0.0
            val likely = moves.takeWhile { m -> (share < LIKELY_SHARE).also { share += m.probability } }
            var left = random.nextDouble() * likely.sumOf { it.probability }
            return (likely.firstOrNull { left -= it.probability; left < 0 } ?: likely.last()).move
        }
    }
}
