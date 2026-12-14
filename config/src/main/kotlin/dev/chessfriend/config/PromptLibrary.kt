package dev.chessfriend.config

import dev.chessfriend.coach.CoachPrompts
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** A coach persona on disk. */
data class CoachFile(
    val name: String,
    /** Ships with the app: it can be edited and reset, but not renamed or deleted. */
    val builtIn: Boolean,
    /** A built-in whose text differs from the one that ships. */
    val edited: Boolean,
)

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
            gameReview = read("game-review"),
        )
    }

    fun systemPromptFile(name: String): File = File(systemDir, "$name.md")

    /** The personas of [systemPrompts], with what can be done to each. */
    fun coaches(): List<CoachFile> = systemPrompts().map { name ->
        val builtIn = name in DEFAULT_SYSTEM
        CoachFile(name, builtIn, edited = builtIn && sha256(systemPromptFile(name).readText()) != sha256(resource("system/$name.md")))
    }

    fun coachText(name: String): String = systemPromptFile(name).readText().replace("\r\n", "\n")

    /** What a new coach starts from: the standard coach as it ships, with its rules about the brief. */
    fun starterText(): String = resource("system/${DEFAULT_SYSTEM.first()}.md")

    /**
     * Why [name] can't be a coach's name, in words for the user; null when it can.
     * The name is the file name, so it must work on every system. [current] is the
     * coach being renamed, which may keep its name or change its case.
     */
    fun nameProblem(name: String, current: String? = null): String? = when {
        name == current -> null
        name.isBlank() -> "Enter a name."
        name.length > MAX_NAME -> "Use at most $MAX_NAME characters."
        name.any { it in "<>:\"/\\|?*" || it.isISOControl() } -> "A name can't contain < > : \" / \\ | ? or *."
        name != name.trim() || name.startsWith('.') || name.endsWith('.') -> "A name can't start or end with a dot or a space."
        RESERVED.matches(name.substringBefore('.').trim()) -> "Windows reserves that name. Try another."
        // Regardless of case: on Windows and macOS those would be the same file.
        systemPrompts().any { it != current && it.equals(name, ignoreCase = true) } -> "There's already a coach with that name."
        else -> null
    }

    /** Writes a coach: a new one when [original] is null, otherwise [original], renamed if [name] differs. */
    @Throws(IOException::class)
    fun saveCoach(original: String?, name: String, text: String) {
        require(nameProblem(name, original) == null) { "Bad coach name" }
        require(original == name || original !in DEFAULT_SYSTEM) { "Built-in coaches keep their names" }
        systemDir.mkdirs()
        StoreIo.writeAtomic(systemPromptFile(original ?: name), text)
        // Moved rather than written anew and deleted: when only the case changes, both names are the same file on Windows.
        if (original != null && original != name) {
            Files.move(systemPromptFile(original).toPath(), systemPromptFile(name).toPath(), StandardCopyOption.ATOMIC_MOVE)
        }
    }

    @Throws(IOException::class)
    fun deleteCoach(name: String) {
        require(name !in DEFAULT_SYSTEM) { "Built-in coaches can't be deleted" }
        Files.deleteIfExists(systemPromptFile(name).toPath())
    }

    /** Puts a built-in coach back to the text that ships, so app updates reach it again. */
    @Throws(IOException::class)
    fun resetCoach(name: String) {
        require(name in DEFAULT_SYSTEM) { "Only built-in coaches can be reset" }
        StoreIo.writeAtomic(systemPromptFile(name), resource("system/$name.md"))
        ensureDefaults()
    }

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
        val TEMPLATES = listOf("move-review", "move-and-reply-review", "position-review", "question", "batch-review", "game-review")
        private const val MAX_NAME = 40
        private val RESERVED = Regex("CON|PRN|AUX|NUL|(COM|LPT)[1-9]", RegexOption.IGNORE_CASE)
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
