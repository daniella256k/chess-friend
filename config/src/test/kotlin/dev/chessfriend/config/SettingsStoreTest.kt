package dev.chessfriend.config

import dev.chessfriend.llm.ProviderKind
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsStoreTest {
    private fun tempDir(): File = Files.createTempDirectory("cf-settings").toFile()

    /** Reversible fake "encryption" so the test runs anywhere. */
    private val fakeCodec = object : SecretCodec {
        override fun encode(text: String) = text.reversed()
        override fun decode(data: String) = data.reversed()
    }

    @Test
    fun `defaults when nothing is saved`() {
        val s = SettingsStore(tempDir(), codec = null).load()
        assertEquals(AppSettings().sanitized(), s)
    }

    @Test
    fun `keys go to the key file, not settings json`() {
        val dir = tempDir()
        val store = SettingsStore(dir, codec = fakeCodec)
        val profile = ProviderProfile(ProviderKind.OPENROUTER.defaultBaseUrl, apiKey = "sk-secret", model = "x/y")
        store.save(AppSettings().copy(provider = ProviderSettings().withProfile(ProviderKind.OPENROUTER, profile)))

        assertFalse("sk-secret" in File(dir, "settings.json").readText())
        assertEquals("sk-secret", store.load().activeProfile.apiKey)
        assertEquals("x/y", store.load().activeProfile.model)
    }

    @Test
    fun `keys that can't be decrypted survive a save, and a new key keeps a copy`() {
        val dir = tempDir()
        fun with(key: String) = AppSettings().copy(
            provider = ProviderSettings().withProfile(ProviderKind.OPENROUTER, ProviderProfile(ProviderKind.OPENROUTER.defaultBaseUrl, apiKey = key)),
        )
        SettingsStore(dir, codec = fakeCodec).save(with("sk-old"))
        val keys = File(dir, "api-keys.json")
        val original = keys.readText()

        val broken = object : SecretCodec {
            override fun encode(text: String) = fakeCodec.encode(text)
            override fun decode(data: String): String = error("can't decrypt")
        }
        val store = SettingsStore(dir, codec = broken)
        val loaded = store.load()
        assertTrue(store.keysUnreadable)
        assertEquals("", loaded.activeProfile.apiKey)
        store.save(loaded)
        assertEquals(original, keys.readText())
        // Decryption works again: so does the key.
        assertEquals("sk-old", SettingsStore(dir, codec = fakeCodec).load().activeProfile.apiKey)

        store.save(with("sk-new"))
        assertFalse(store.keysUnreadable)
        assertEquals(original, dir.listFiles()!!.single { it.name.startsWith("api-keys.unreadable-") }.readText())
        assertEquals("sk-new", SettingsStore(dir, codec = fakeCodec).load().activeProfile.apiKey)
    }

    @Test
    fun `without encryption the files are readable by their owner only`() {
        val dir = tempDir()
        if ("posix" !in dir.toPath().fileSystem.supportedFileAttributeViews()) return
        val settings = File(dir, "settings.json").apply { writeText("{ not json") }
        val store = SettingsStore(dir, codec = null)
        store.load() // keeps a copy of the corrupt file
        store.save(AppSettings())
        val copy = dir.listFiles()!!.single { it.name.startsWith("settings.corrupt-") }
        for (file in listOf(settings, copy)) {
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
        }
    }

    @Test
    fun `env references stay readable and resolve`() {
        val dir = tempDir()
        val store = SettingsStore(dir, codec = fakeCodec, env = { if (it == "OR_KEY") "from-env" else null })
        val profile = ProviderProfile(ProviderKind.OPENROUTER.defaultBaseUrl, apiKey = "\${env:OR_KEY}")
        store.save(AppSettings().copy(provider = ProviderSettings().withProfile(ProviderKind.OPENROUTER, profile)))
        assertTrue("\${env:OR_KEY}" in File(dir, "settings.json").readText())
        assertEquals("from-env", store.resolveKey(store.load().activeProfile.apiKey))
    }

    @Test
    fun `reasoning effort is low by default and every choice survives a restart`() {
        val dir = tempDir()
        val store = SettingsStore(dir, codec = null)
        assertEquals(ReasoningSetting.LOW, store.load().generation.reasoningEffort)
        for (choice in ReasoningSetting.entries) {
            store.save(AppSettings().copy(generation = GenerationSettings(reasoningEffort = choice)))
            assertTrue("\"reasoningEffort\": \"${choice.name}\"" in File(dir, "settings.json").readText())
            assertEquals(choice, SettingsStore(dir, codec = null).load().generation.reasoningEffort)
        }
        // Files from before this setting had its own type still load.
        File(dir, "settings.json").writeText("""{"generation":{"reasoningEffort":"MEDIUM"}}""")
        assertEquals(ReasoningSetting.MEDIUM, SettingsStore(dir, codec = null).load().generation.reasoningEffort)
    }

    @Test
    fun `review delay is clamped and the old lock setting is ignored`() {
        val dir = tempDir()
        File(dir, "settings.json").writeText("""{"coach":{"lockBoardWhileCoaching":true,"reviewDelaySeconds":99}}""")
        assertEquals(30.0, SettingsStore(dir, codec = null).load().coach.reviewDelaySeconds)
        assertEquals(3.0, AppSettings().coach.reviewDelaySeconds)
    }

    @Test
    fun `the old vsEngine switch becomes an opponent`() {
        fun load(play: String): PlaySettings {
            val dir = tempDir()
            File(dir, "settings.json").writeText("""{"play": $play}""")
            return SettingsStore(dir, codec = null).load().play
        }
        assertEquals(Opponent.FREE_PLAY, load("""{"vsEngine": false, "engineElo": 1800}""").opponent)
        assertEquals(1800, load("""{"vsEngine": false, "engineElo": 1800}""").engineElo)
        assertEquals(Opponent.STOCKFISH, load("""{"vsEngine": true}""").opponent)
        assertEquals(Opponent.MAIA, load("""{"vsEngine": false, "opponent": "MAIA"}""").opponent)
    }

    @Test
    fun `each opponent keeps its own rating`() {
        val store = SettingsStore(tempDir(), codec = null)
        val maia = PlaySettings(opponent = Opponent.MAIA, engineElo = 2000).withElo(400)
        store.save(AppSettings(play = maia))
        val play = store.load().play
        assertEquals(Opponent.MAIA, play.opponent)
        assertEquals(600, play.elo)
        assertEquals(2000, play.copy(opponent = Opponent.STOCKFISH).elo)
        assertEquals(2600, play.withElo(3000).elo)
    }

    @Test
    fun `partial and corrupt files`() {
        val dir = tempDir()
        File(dir, "settings.json").writeText("""{"engine":{"depth":999},"unknown":1}""")
        val loaded = SettingsStore(dir, codec = null).load()
        assertEquals(60, loaded.engine.depth) // clamped
        assertEquals(3, loaded.engine.multiPv) // default filled in

        File(dir, "settings.json").writeText("{ not json")
        assertEquals(AppSettings().sanitized(), SettingsStore(dir, codec = null).load())
        assertTrue(dir.listFiles()!!.any { it.name.startsWith("settings.corrupt-") })
    }

    @Test
    fun `prompt library seeds defaults and keeps edits`() {
        val dir = tempDir()
        val lib = PromptLibrary(dir)
        lib.ensureDefaults()
        assertEquals(listOf("annotator", "beginner", "coach"), lib.systemPrompts())
        lib.systemPromptFile("coach").writeText("Edited")
        lib.ensureDefaults()
        assertEquals("Edited", lib.load("coach").system)
        assertTrue("{{brief}}" in lib.load("coach").moveReview)
    }

    @Test
    fun `unedited defaults are upgraded, edited ones kept`() {
        val dir = tempDir()
        val lib = PromptLibrary(dir)
        lib.ensureDefaults()
        val manifest = File(dir, ".defaults.json")
        // Pretend an older app wrote different defaults: both files and their recorded hashes.
        File(dir, "question.md").writeText("old default question")
        File(dir, "move-review.md").writeText("old default review")
        val oldHashes = mapOf(
            "question.md" to sha("old default question"),
            "move-review.md" to sha("old default review"),
        )
        val m = kotlinx.serialization.json.Json.decodeFromString<Map<String, String>>(manifest.readText()) + oldHashes
        manifest.writeText(kotlinx.serialization.json.Json.encodeToString(m))
        File(dir, "move-review.md").writeText("my own edit") // edited after install

        lib.ensureDefaults()
        assertTrue("{{question}}" in File(dir, "question.md").readText(), "unedited file upgraded")
        assertEquals("my own edit", File(dir, "move-review.md").readText(), "edited file kept")
    }

    @Test
    fun `older install without manifest keeps unknown files`() {
        val dir = tempDir()
        File(dir, "system").mkdirs()
        File(dir, "question.md").writeText("something the user wrote")
        PromptLibrary(dir).ensureDefaults()
        assertEquals("something the user wrote", File(dir, "question.md").readText())
        assertTrue(File(dir, "move-and-reply-review.md").isFile, "new templates still appear")
    }

    /** Seeds defaults, then writes system/socratic.md as [text], recording [recorded] as its manifest hash (null: no entry). */
    private fun withRetired(text: String, recorded: String?): File {
        val dir = tempDir()
        PromptLibrary(dir).ensureDefaults()
        File(dir, "system/socratic.md").writeText(text)
        val manifest = File(dir, ".defaults.json")
        val m = kotlinx.serialization.json.Json.decodeFromString<Map<String, String>>(manifest.readText()) +
            (recorded?.let { mapOf("system/socratic.md" to it) } ?: emptyMap())
        manifest.writeText(kotlinx.serialization.json.Json.encodeToString(m))
        PromptLibrary(dir).ensureDefaults()
        return dir
    }

    private fun manifestOf(dir: File) =
        kotlinx.serialization.json.Json.decodeFromString<Map<String, String>>(File(dir, ".defaults.json").readText())

    @Test
    fun `untouched retired persona is removed with its manifest entry`() {
        val dir = withRetired("old socratic default", recorded = sha("old socratic default"))
        assertFalse(File(dir, "system/socratic.md").exists())
        assertFalse("system/socratic.md" in manifestOf(dir))
        assertEquals(listOf("annotator", "beginner", "coach"), PromptLibrary(dir).systemPrompts())
    }

    @Test
    fun `edited retired persona is kept`() {
        val dir = withRetired("my socratic edit", recorded = sha("old socratic default"))
        assertEquals("my socratic edit", File(dir, "system/socratic.md").readText())
        assertTrue("socratic" in PromptLibrary(dir).systemPrompts())
    }

    @Test
    fun `retired persona without manifest entry is kept`() {
        val dir = withRetired("old socratic default", recorded = null)
        assertEquals("old socratic default", File(dir, "system/socratic.md").readText())
        assertFalse("system/socratic.md" in manifestOf(dir))
    }

    private fun sha(text: String) = java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    @Test
    fun `coaches are created, renamed and deleted`() {
        val lib = PromptLibrary(tempDir()).apply { ensureDefaults() }
        lib.saveCoach(null, "Pirate Pete", "Arr")
        assertEquals("Arr", lib.load("Pirate Pete").system)
        // Only the case changes: the same file on Windows and macOS, and it must survive.
        lib.saveCoach("Pirate Pete", "pirate pete", "Arr!")
        assertEquals(listOf("annotator", "beginner", "coach", "pirate pete"), lib.systemPrompts())
        lib.saveCoach("pirate pete", "Captain", "Ahoy")
        assertEquals(listOf("Captain", "annotator", "beginner", "coach"), lib.systemPrompts())
        assertEquals("Ahoy", lib.coachText("Captain"))
        lib.deleteCoach("Captain")
        assertEquals(listOf("annotator", "beginner", "coach"), lib.systemPrompts())
    }

    @Test
    fun `bad coach names are refused`() {
        val lib = PromptLibrary(tempDir()).apply { ensureDefaults() }
        lib.saveCoach(null, "Pete", "Arr")
        for (bad in listOf("", "  ", "../x", "a\\b", "a:b", "what?", "CON", "nul.txt", "lpt1", ".hidden", "dot.", " x", "a\nb", "x".repeat(41), "Coach", "pete")) {
            assertTrue(lib.nameProblem(bad) != null, "'$bad' should be refused")
        }
        for (good in listOf("Pirate Pete", "Dr. No", "Zoë", "console", "コーチ")) assertEquals(null, lib.nameProblem(good))
        assertEquals(null, lib.nameProblem("PETE", current = "Pete"))
        assertTrue(lib.nameProblem("coach", current = "Pete") != null)
        assertFailsWith<IllegalArgumentException> { lib.saveCoach(null, "coach", "x") }
    }

    @Test
    fun `built-in coaches can be edited and reset, not renamed or deleted`() {
        val dir = tempDir()
        val lib = PromptLibrary(dir).apply { ensureDefaults() }
        val original = lib.coachText("beginner")
        assertFalse(lib.coaches().any { it.edited })
        lib.saveCoach("beginner", "beginner", "Mine")
        lib.ensureDefaults()
        assertEquals("Mine", lib.coachText("beginner"))
        assertEquals(listOf("beginner"), lib.coaches().filter { it.edited }.map { it.name })
        assertFailsWith<IllegalArgumentException> { lib.saveCoach("beginner", "novice", "Mine") }
        assertFailsWith<IllegalArgumentException> { lib.deleteCoach("beginner") }
        lib.resetCoach("beginner")
        assertEquals(original, lib.coachText("beginner"))
        assertFalse(lib.coaches().any { it.edited })
        assertEquals(sha(original), manifestOf(dir)["system/beginner.md"]) // so updates reach it again
    }

    @Test
    fun `dpapi round trip on windows`() {
        val codec = Dpapi.codecOrNull() ?: return
        assertEquals("hello", codec.decode(codec.encode("hello")))
    }
}
