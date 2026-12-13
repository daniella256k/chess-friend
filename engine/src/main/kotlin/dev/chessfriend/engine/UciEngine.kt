package dev.chessfriend.engine

import dev.chessfriend.core.UciMove
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.Writer
import kotlin.concurrent.thread

/**
 * A UCI engine running as a child process (Stockfish, or any UCI engine).
 *
 * One command runs at a time (a [Mutex] serializes them). Output is read by a
 * daemon thread into a channel, so waiting for it is cancellable: cancelling
 * a search sends `stop` and drains the engine back to idle before returning.
 */
class UciEngine private constructor(
    private val process: Process,
    private val lines: Channel<String>,
    private val writer: Writer,
) : ChessEngine {
    override var name: String = "UCI engine"
        private set

    private val mutex = Mutex()
    private val sentOptions = mutableMapOf<String, String>()
    private val spinOptions = mutableMapOf<String, IntRange>()
    private val knownOptions = mutableSetOf<String>()

    override suspend fun analyse(fen: String, limits: SearchLimits, multiPv: Int): EngineAnalysis = mutex.withLock {
        setStrength(null)
        setOption("MultiPV", multiPv.coerceAtLeast(1).toString())
        send("position fen $fen")

        val latest = sortedMapOf<Int, UciParser.Info>()
        var maxDepth = 0
        val best = runSearch(limits) { line ->
            UciParser.parseInfo(line)?.let { info ->
                val previous = latest[info.multiPv]
                // Prefer exact scores; a bound only replaces a bound or a shallower line.
                if (previous == null || !info.isBound || previous.isBound || info.depth > previous.depth) {
                    latest[info.multiPv] = info
                }
                if (info.multiPv == 1) maxDepth = maxOf(maxDepth, info.depth)
            }
        }
        val engineLines = latest.values
            // Lines from an older depth iteration can linger when MultiPV > legal moves count; keep the fresh ones.
            .filter { it.depth >= maxDepth - 1 || it.pv.isEmpty() }
            .map { EngineLine(it.multiPv, it.depth, it.score, it.pv) }
            .sortedByDescending { it.score.toCentipawns() }
            .mapIndexed { index, line -> line.copy(rank = index + 1) }
        EngineAnalysis(fen, maxDepth, engineLines, best)
    }

    override suspend fun bestMove(fen: String, limits: SearchLimits, strength: Strength?): UciMove? = mutex.withLock {
        setOption("MultiPV", "1")
        setStrength(strength)
        send("position fen $fen")
        runSearch(limits) { }
    }

    override suspend fun newGame() = mutex.withLock {
        send("ucinewgame")
        awaitReady()
    }

    /** False once the engine process has exited, or the system killed it (as Android may, in the background). */
    val isAlive: Boolean get() = process.isAlive

    override fun close() {
        runCatching { writer.write("quit\n"); writer.flush() }
        if (!process.waitFor(1, java.util.concurrent.TimeUnit.SECONDS)) process.destroyForcibly()
    }

    // internals

    /**
     * Starts a search and reads lines until `bestmove`; on cancellation stops the search first so the
     * engine is idle again. Sending `go` can't be cancelled: otherwise a search could start with nobody
     * reading its `bestmove`, and every later search would get the answer to the one before it.
     */
    private suspend fun runSearch(limits: SearchLimits, onLine: (String) -> Unit): UciMove? {
        withContext(NonCancellable) { send(limits.toGoCommand()) }
        try {
            while (true) {
                val line = receive()
                if (line.startsWith("bestmove")) return UciParser.parseBestMove(line)
                onLine(line)
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                runCatching {
                    send("stop")
                    withTimeout(5_000) { while (!receive().startsWith("bestmove")) Unit }
                }
            }
            throw e
        }
    }

    private suspend fun setStrength(strength: Strength?) {
        if (strength == null) {
            if ("UCI_LimitStrength" in knownOptions) setOption("UCI_LimitStrength", "false")
            return
        }
        if ("UCI_LimitStrength" !in knownOptions) return
        setOption("UCI_LimitStrength", "true")
        val range = spinOptions["UCI_Elo"]
        val elo = if (range != null) strength.elo.coerceIn(range) else strength.elo
        setOption("UCI_Elo", elo.toString())
    }

    private suspend fun setOption(name: String, value: String) {
        if (name !in knownOptions || sentOptions[name] == value) return
        send("setoption name $name value $value")
        sentOptions[name] = value
    }

    private suspend fun receive(): String =
        lines.receiveCatching().getOrNull() ?: throw EngineException("Engine '$name' exited unexpectedly")

    private suspend fun awaitReady(timeoutMs: Long = 10_000) {
        send("isready")
        withTimeout(timeoutMs) { while (receive() != "readyok") Unit }
    }

    private suspend fun send(command: String) = withContext(Dispatchers.IO) {
        writer.write(command)
        writer.write("\n")
        writer.flush()
    }

    private suspend fun handshake(options: EngineOptions) {
        send("uci")
        withTimeout(10_000) {
            while (true) {
                val line = receive()
                if (line == "uciok") break
                UciParser.parseIdName(line)?.let { name = it }
                parseOption(line)
            }
        }
        setOption("Threads", options.threads.toString())
        setOption("Hash", options.hashMb.toString())
        awaitReady()
    }

    /** Records `option name X type spin ... min A max B` so we only send options the engine has. */
    private fun parseOption(line: String) {
        if (!line.startsWith("option name ")) return
        val rest = line.removePrefix("option name ")
        val typeAt = rest.indexOf(" type ")
        if (typeAt < 0) return
        val optName = rest.substring(0, typeAt)
        knownOptions += optName
        val tokens = rest.substring(typeAt).split(' ')
        val min = tokens.indexOf("min").takeIf { it >= 0 }?.let { tokens.getOrNull(it + 1)?.toIntOrNull() }
        val max = tokens.indexOf("max").takeIf { it >= 0 }?.let { tokens.getOrNull(it + 1)?.toIntOrNull() }
        if (min != null && max != null) spinOptions[optName] = min..max
    }

    companion object {
        /** Starts the engine at [path] and completes the UCI handshake. */
        suspend fun start(path: String, options: EngineOptions = EngineOptions()): UciEngine {
            val file = File(path)
            if (!file.isFile) throw EngineException("Engine not found at '$path'")
            val process = withContext(Dispatchers.IO) {
                try {
                    ProcessBuilder(file.absolutePath)
                        .directory(file.absoluteFile.parentFile)
                        .redirectErrorStream(true)
                        .start()
                } catch (e: Exception) {
                    throw EngineException("Could not start engine '$path': ${e.message}", e)
                }
            }
            val lines = Channel<String>(Channel.UNLIMITED)
            thread(isDaemon = true, name = "uci-reader-${file.name}") {
                try {
                    process.inputStream.bufferedReader().forEachLine { lines.trySend(it.trim()) }
                } finally {
                    lines.close()
                }
            }
            val engine = UciEngine(process, lines, process.outputStream.bufferedWriter())
            try {
                engine.handshake(options)
            } catch (e: Exception) {
                engine.close()
                throw if (e is EngineException) e else EngineException("Engine '$path' did not answer the UCI handshake", e)
            }
            return engine
        }
    }
}
