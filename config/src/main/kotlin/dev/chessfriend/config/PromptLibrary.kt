package dev.chessfriend.config

import dev.chessfriend.coach.CoachPrompts
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Prompt files on disk. Defaults ship as resources and are copied out on
 * first run. New `.md` files in `prompts/system` show up as personas.
 *
 * Upgrades: `.defaults.json` records the hash of each default as it was
 * written. When a newer app ships a changed default, a file still matching
 * its recorded hash (never edited) is replaced; an edited file is left alone.
 * Delete a file to get the current default back.
 */
class PromptLibrary(private val dir: File) {
    private val systemDir = File(dir, "system")
    private val manifestFile = File(dir, ".defaults.json")

    fun ensureDefaults() {
        systemDir.mkdirs()
        val manifest = readManifest().toMutableMap()
        val files = DEFAULT_SYSTEM.map { "system/$it.md" } + TEMPLATES.map { "$it.md" }
        for (relative in files) {
            val target = File(dir, relative)
            val bundled = resource(relative)
            val bundledHash = sha256(bundled)
            when {
                !target.exists() -> target.writeText(bundled)
                manifest[relative] == sha256(target.readText()) && manifest[relative] != bundledHash -> target.writeText(bundled)
                // No record yet (older install): only claim the file if it already is the current default.
                manifest[relative] == null && sha256(target.readText()) != bundledHash -> continue
            }
            manifest[relative] = bundledHash
        }
        // Retired defaults go too, unless edited: an edited copy (or one we never recorded) is the user's now.
        for (name in RETIRED_SYSTEM) {
            val relative = "system/$name.md"
            val target = File(dir, relative)
            if (target.isFile && manifest[relative] == sha256(target.readText()) && target.delete()) manifest.remove(relative)
        }
        StoreIo.writeAtomic(manifestFile, json.encodeToString(manifest))
    }

    /** Persona names (file names without `.md`), sorted. */
    fun systemPrompts(): List<String> =
        systemDir.listFiles { f -> f.isFile && f.extension == "md" }?.map { it.nameWithoutExtension }?.sorted().orEmpty()

    fun load(systemPrompt: String): CoachPrompts {
        ensureDefaults()
        val system = File(systemDir, "$systemPrompt.md").takeIf { it.isFile }
            ?: File(systemDir, "${DEFAULT_SYSTEM.first()}.md")
        return CoachPrompts(
            system = system.readText().trim(),
            moveReview = read("move-review"),
            moveAndReplyReview = read("move-and-reply-review"),
            positionReview = read("position-review"),
            question = read("question"),
            batchReview = read("batch-review"),
        )
    }

    fun systemPromptFile(name: String): File = File(systemDir, "$name.md")

    private fun read(name: String): String {
        val file = File(dir, "$name.md")
        return if (file.isFile) file.readText().trim() else resource("$name.md").trim()
    }

    private fun readManifest(): Map<String, String> =
        runCatching { json.decodeFromString<Map<String, String>>(manifestFile.readText()) }.getOrDefault(emptyMap())

    private fun resource(relative: String): String =
        PromptLibrary::class.java.getResource("/default-prompts/$relative")?.readText()?.replace("\r\n", "\n")
            ?: error("Missing bundled prompt $relative")

    companion object {
        val DEFAULT_SYSTEM = listOf("coach", "annotator", "beginner")
        /** Personas that used to ship. Unedited copies are removed on upgrade. */
        val RETIRED_SYSTEM = listOf("terse-gm", "socratic")
        val TEMPLATES = listOf("move-review", "move-and-reply-review", "position-review", "question", "batch-review")
        private val json = Json { prettyPrint = true }

        private fun sha256(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.replace("\r\n", "\n").toByteArray())
                .joinToString("") { "%02x".format(it) }
    }
}

/** File helpers shared by the stores. */
internal object StoreIo {
    fun writeAtomic(file: File, content: String) = SettingsStore.writeAtomic(file, content)
}
