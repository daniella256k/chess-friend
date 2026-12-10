package dev.chessfriend.config

import dev.chessfriend.llm.ProviderKind
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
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
    fun `env references stay readable and resolve`() {
        val dir = tempDir()
        val store = SettingsStore(dir, codec = fakeCodec, env = { if (it == "OR_KEY") "from-env" else null })
        val profile = ProviderProfile(ProviderKind.OPENROUTER.defaultBaseUrl, apiKey = "\${env:OR_KEY}")
        store.save(AppSettings().copy(provider = ProviderSettings().withProfile(ProviderKind.OPENROUTER, profile)))
        assertTrue("\${env:OR_KEY}" in File(dir, "settings.json").readText())
        assertEquals("from-env", store.resolveKey(store.load().activeProfile.apiKey))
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
        assertEquals(listOf("coach", "socratic", "terse-gm"), lib.systemPrompts())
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

    private fun sha(text: String) = java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    @Test
    fun `dpapi round trip on windows`() {
        val codec = Dpapi.codecOrNull() ?: return
        assertEquals("hello", codec.decode(codec.encode("hello")))
    }
}
