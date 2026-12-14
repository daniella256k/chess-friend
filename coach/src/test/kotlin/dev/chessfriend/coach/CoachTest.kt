package dev.chessfriend.coach

import dev.chessfriend.analysis.Analyzer
import dev.chessfriend.core.Color
import dev.chessfriend.core.Game
import dev.chessfriend.core.Openings
import dev.chessfriend.llm.ChatRequest
import dev.chessfriend.llm.LlmEvent
import dev.chessfriend.llm.LlmProvider
import dev.chessfriend.llm.ModelInfo
import dev.chessfriend.llm.ProviderKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private class EchoProvider(private val reply: String = "Nice move.") : LlmProvider {
    val requests = mutableListOf<ChatRequest>()
    override val kind = ProviderKind.CUSTOM
    override fun stream(request: ChatRequest): Flow<LlmEvent> {
        requests += request
        return flowOf(LlmEvent.Text(reply), LlmEvent.Finished("stop"))
    }
    override suspend fun listModels() = emptyList<ModelInfo>()
}

class CoachTest {
    private val prompts = CoachPrompts(
        system = "You are a coach.",
        moveReview = "Review {{move}}.\n<brief>\n{{brief}}\n</brief>",
        moveAndReplyReview = "Review {{move}} and {{reply}}.\n<brief>\n{{brief}}\n</brief>",
        positionReview = "Look.\n<brief>\n{{brief}}\n</brief>",
        question = "{{question}}\n<brief>\n{{brief}}\n</brief>",
        batchReview = "Live: {{moves}} as {{player}}.\n<brief>\n{{brief}}\n</brief>",
        gameReview = "Game {{span}}.\n{{outline}}\n<brief>\n{{brief}}\n</brief>",
    )

    @Test
    fun `template renders and leaves unknown placeholders`() {
        assertEquals("a 1 {{b}}", PromptTemplate.render("a {{ x }} {{b}}", mapOf("x" to "1")))
    }

    @Test
    fun `brief contains the facts without an engine`() = runTest {
        val game = Game()
        listOf("e2e4", "e7e5", "g1f3").forEach { game.play(it) }
        val analyzer = Analyzer(null)
        val insight = analyzer.move(game.lastMove!!)
        val brief = BriefBuilder().build(
            BriefInput(Color.WHITE, game.moves, game.startFen, analyzer.position(game.position.fen), insight)
        )
        assertContains(brief, "Moves: 1. e4 e5 2. Nf3")
        assertContains(brief, "2. Nf3 by the student")
        assertContains(brief, "Black to move")
        assertContains(brief, "No engine evaluation available")
        assertContains(brief, "Before 2. Nf3:")
        assertContains(brief, "White: Ke1")
    }

    @Test
    fun `brief covers the opponent reply and numbers lines`() = runTest {
        val game = Game()
        val mine = game.play("e2e4")!!
        val reply = game.play("c7c5")!!
        val analyzer = Analyzer(null)
        val brief = BriefBuilder().build(
            BriefInput(
                Color.WHITE, game.moves, game.startFen, analyzer.position(game.position.fen),
                analyzer.move(mine), analyzer.move(reply), opponent = "Stockfish limited to about 1500 Elo",
            )
        )
        assertContains(brief, "## Opponent's reply: 1... c5")
        assertContains(brief, "1... c5 by the opponent")
        assertContains(brief, "Stockfish limited to about 1500 Elo")
    }

    @Test
    fun `batch brief lists every move and details the latest`() = runTest {
        val game = Game()
        listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "f8c5").forEach { game.play(it) }
        val analyzer = Analyzer(null)
        val batch = game.moves.drop(2).map { analyzer.move(it) }
        val brief = BriefBuilder().build(
            BriefInput(
                Color.WHITE, game.moves, game.startFen, batch.last().after, opponent = "Stockfish",
                batch = batch, showCurrentLines = false,
            )
        )
        assertContains(brief, "## Moves since the last review")
        assertContains(brief, "- 2. Nf3 by the student")
        assertContains(brief, "- 2... Nc6 by the opponent")
        assertContains(brief, "## Student's latest move: 3. Bc4")
        assertContains(brief, "## Opponent's reply: 3... Bc5")
        assertTrue("## Move under review" !in brief)
    }

    @Test
    fun `brief names the opening and where theory ended`() = runTest {
        val game = Game()
        listOf("e4", "e6", "d4", "d5", "a3", "a6").forEach { game.playSan(it) }
        val current = Analyzer(null).position(game.position.fen)
        fun build(plies: Int) = BriefBuilder().build(
            BriefInput(Color.WHITE, game.moves, game.startFen, current, opening = Openings.classify(game.positions.take(plies + 1).map { it.fen }))
        )
        assertContains(build(4), "Opening: French Defense")
        assertContains(build(4), "still in known opening theory")
        assertContains(build(6), "left known opening theory after")
        val none = BriefBuilder().build(BriefInput(Color.WHITE, game.moves, game.startFen, current))
        assertTrue("Opening:" !in none)
    }

    @Test
    fun `brief reports a threefold repetition from the game status`() = runTest {
        val game = Game()
        repeat(2) { listOf("g1f3", "g8f6", "f3g1", "f6g8").forEach { game.play(it) } }
        assertEquals(dev.chessfriend.core.GameStatus.Draw("threefold repetition"), game.status)
        val current = Analyzer(null).position(game.position.fen)
        val brief = BriefBuilder().build(BriefInput(Color.WHITE, game.moves, game.startFen, current, gameStatus = game.status))
        assertContains(brief, "Status: draw by threefold repetition")
        assertContains(BriefBuilder().build(BriefInput(Color.WHITE, game.moves, game.startFen, current)), "Status: in progress")
    }

    @Test
    fun `threat lines are marked as a static check`() = runTest {
        val game = Game()
        listOf("d2d4", "e7e5", "c1g5").forEach { game.play(it) } // 2. Bg5?? hangs the bishop to Qxg5
        val analyzer = Analyzer(null)
        val brief = BriefBuilder().build(
            BriefInput(Color.WHITE, game.moves, game.startFen, analyzer.position(game.position.fen), analyzer.move(game.lastMove!!))
        )
        assertContains(brief, "White has pieces en prise ${BriefBuilder.STATIC_CHECK}: bishop on g5")
        assertContains(brief, "Black's attacked pieces ${BriefBuilder.STATIC_CHECK}:")
        assertContains(BriefBuilder.STATIC_CHECK, "can miss pins")
    }

    @Test
    fun `current engine lines can be withheld`()= runTest {
        val game = Game()
        game.play("e2e4")
        val line = dev.chessfriend.analysis.LineInsight(1, null, listOf("c5", "Nf3"), dev.chessfriend.analysis.Eval(dev.chessfriend.engine.Score(cp = 30)), 20)
        val current = Analyzer(null).position(game.position.fen).copy(lines = listOf(line))
        fun build(show: Boolean) = BriefBuilder().build(BriefInput(Color.WHITE, game.moves, game.startFen, current, showCurrentLines = show))
        assertContains(build(true), "1. 1... c5 2. Nf3")
        assertTrue("c5 2. Nf3" !in build(false))
        assertContains(build(false), "withheld on purpose")
    }

    @Test
    fun `live review uses the batch template`() = runTest {
        val provider = EchoProvider()
        val session = CoachSession(provider, prompts, CoachSettings(model = "m"))
        session.reviewBatch("B", "2. Nf3 Nc6", "White").toList()
        assertContains(provider.requests.single().messages.last().content, "Live: 2. Nf3 Nc6 as White.")
    }

    @Test
    fun `an interrupted reply leaves no history`() = runTest {
        val provider = object : LlmProvider {
            val requests = mutableListOf<ChatRequest>()
            override val kind = ProviderKind.CUSTOM
            override fun stream(request: ChatRequest): Flow<LlmEvent> {
                requests += request
                return kotlinx.coroutines.flow.flow {
                    emit(LlmEvent.Text("Half a th"))
                    throw kotlinx.coroutines.CancellationException("next move")
                }
            }
            override suspend fun listModels() = emptyList<ModelInfo>()
        }
        val session = CoachSession(provider, prompts, CoachSettings(model = "m"))
        runCatching { session.reviewBatch("B", "1. e4", "White").toList() }
        assertTrue(session.messages.isEmpty())
    }

    @Test
    fun `reply review uses the reply template`() = runTest {
        val provider = EchoProvider()
        val session = CoachSession(provider, prompts, CoachSettings(model = "m"))
        session.reviewMove("B", "1. e4", "White", "1... c5").toList()
        assertContains(provider.requests.single().messages.last().content, "Review 1. e4 and 1... c5.")
    }

    @Test
    fun `session keeps history with briefs omitted`() = runTest {
        val provider = EchoProvider()
        val session = CoachSession(provider, prompts, CoachSettings(model = "m"))
        session.reviewMove("BIG BRIEF", "e4", "White").toList()
        session.question("BRIEF 2", "Why?", "White").toList()

        val second = provider.requests[1].messages
        assertEquals("You are a coach.", second.first().content)
        assertTrue(second[1].content.contains("(earlier position, omitted)"))
        assertTrue("BIG BRIEF" !in second[1].content)
        assertEquals("Nice move.", second[2].content)
        assertContains(second.last().content, "BRIEF 2")
    }

    @Test
    fun `forget drops only the tagged exchanges`() = runTest {
        val session = CoachSession(EchoProvider(), prompts, CoachSettings(model = "m"))
        session.reviewMove("B", "e4", "White", tag = 1).toList()
        session.question("B", "Why?", "White").toList()
        session.reviewBatch("B", "2. Nf3", "White", tag = 2).toList()
        assertEquals(6, session.messages.size)

        session.forget(setOf(2L))
        assertEquals(4, session.messages.size)
        assertContains(session.messages[0].content, "e4")
        assertContains(session.messages[2].content, "Why?")
    }

    @Test
    fun `an empty reply stays out of the history`() = runTest {
        val session = CoachSession(EchoProvider(reply = ""), prompts, CoachSettings(model = "m"))
        session.question("facts", "Why?", "White").toList()
        assertTrue(session.messages.isEmpty())
    }

    @Test
    fun `a game review is split by its headings`() {
        val moments = listOf("6... Nf6", "16. Qb8+")
        assertEquals("## The Story\n## 6... Nf6\n## 16. Qb8+\n## Takeaways", ReviewText.outline(moments))
        val chapters = ReviewText.parse(
            "## The Story\nA sharp loss.\n\n### **6…Nf6?!**\nBlocks the mate.\n## An aside\nMore.\n## 16. Qb8+\nThe end.\n## Takeaways\n1. Castle.",
            moments,
        )
        assertEquals("A sharp loss.", chapters.story)
        assertEquals(listOf("Blocks the mate.\n**An aside**\nMore.", "The end."), chapters.moments)
        assertEquals("1. Castle.", chapters.takeaways)
        // 1. e4 is not 11. e4; and a reply without headings is all story.
        assertEquals(listOf("", "Late."), ReviewText.parse("## 11. e4\nLate.", listOf("1. e4", "11. e4")).moments)
        assertEquals("Just text.", ReviewText.parse("Just text.", moments).story)
    }

    @Test
    fun `the game brief covers every move but keeps quiet about the current position`() = runTest {
        val game = Game()
        listOf("f2f3", "e7e5", "g2g4", "d8h4").forEach { game.play(it) }
        val insights = game.moves.map { Analyzer(null).move(it) }
        val moments = dev.chessfriend.analysis.KeyMoments.pick(insights, Color.WHITE, isOver = true)
        val over = BriefBuilder().buildGame(GameBriefInput(Color.WHITE, insights, moments, game.status, "Stockfish"))
        assertContains(over, "Result: checkmate, Black wins.")
        assertContains(over, "## Key moment 1: 2... Qh4#")
        assertContains(over, "2... Qh4# by the opponent")
        val going = BriefBuilder().buildGame(GameBriefInput(Color.WHITE, insights.take(2), emptyList(), dev.chessfriend.core.GameStatus.Ongoing))
        assertContains(going, "still in progress")
    }

    @Test
    fun `a game review is sent without the chat but remembered`() = runTest {
        val provider = EchoProvider()
        val session = CoachSession(provider, prompts, CoachSettings(model = "m"))
        session.question("b", "Hi?", "White").toList()
        session.reviewGame("FACTS", "the whole game", "## The Story", "White", tag = 7).toList()
        assertEquals(2, provider.requests.last().messages.size)
        assertContains(provider.requests.last().messages.last().content, "Game the whole game.")
        assertEquals(4, session.messages.size)
    }
}
