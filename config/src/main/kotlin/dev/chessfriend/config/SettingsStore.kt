package dev.chessfriend.config

import dev.chessfriend.llm.ProviderKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermissions
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64

/** Encrypts API keys at rest. On Windows: DPAPI, tied to the user account. */
interface SecretCodec {
    fun encode(text: String): String
    fun decode(data: String): String
}

/**
 * Loads and saves [AppSettings] as `settings.json` in [dir].
 *
 * Following red-ledger: API keys go to a separate `api-keys.json`, encrypted
 * with [codec] when there is one, and `settings.json` holds them blank. A key
 * written as `${env:NAME}` stays in `settings.json` as written and is read
 * from the environment at use. Without a codec (macOS, Linux) keys stay in
 * `settings.json`, which only the user's own account can read. Writes are atomic (temp file + rename), and a
 * corrupt settings file is copied aside rather than lost. A key file that can't
 * be read is left alone, as it may work again next time; only entering a new
 * key replaces it, and then it's copied aside too.
 */
class SettingsStore(
    private val dir: File,
    private val codec: SecretCodec? = Dpapi.codecOrNull(),
    private val env: (String) -> String? = System::getenv,
) {
    private val settingsFile = File(dir, "settings.json")
    private val keysFile = File(dir, "api-keys.json")

    val keysEncrypted: Boolean get() = codec != null

    /** True when there are saved keys, but they couldn't be read or decrypted. */
    var keysUnreadable = false
        private set

    fun load(): AppSettings {
        dir.mkdirs()
        var settings = if (settingsFile.isFile) {
            try {
                decode(settingsFile.readText())
            } catch (e: Exception) {
                // Through writeAtomic, so the copy is private too: it may hold keys.
                writeAtomic(File(dir, "settings.corrupt-${stamp()}.json"), settingsFile.readText())
                AppSettings()
            }
        } else AppSettings()

        // Merge stored keys into blank fields.
        val keys = readKeys()
        if (keys.isNotEmpty()) {
            var providers = settings.provider
            for (kind in ProviderKind.entries) {
                val stored = keys[kind.name] ?: continue
                val profile = providers.profile(kind)
                if (profile.apiKey.isBlank()) providers = providers.withProfile(kind, profile.copy(apiKey = stored))
            }
            settings = settings.copy(provider = providers)
        }
        return settings.sanitized()
    }

    fun save(settings: AppSettings): AppSettings {
        val clean = settings.sanitized()
        val codec = codec
        dir.mkdirs()
        if (codec != null) {
            val secrets = mutableMapOf<String, String>()
            var onDisk = clean.provider
            for (kind in ProviderKind.entries) {
                val key = clean.provider.profile(kind).apiKey
                if (key.isBlank() || isReference(key)) continue
                secrets[kind.name] = key
                onDisk = onDisk.withProfile(kind, onDisk.profile(kind).copy(apiKey = ""))
            }
            // Keys first: if the settings write then fails, the old file still has them.
            if (!keysUnreadable || secrets.isNotEmpty()) {
                if (keysUnreadable && keysFile.isFile) {
                    val copy = File(dir, "api-keys.unreadable-${stamp()}.json")
                    Files.copy(keysFile.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
                }
                writeAtomic(keysFile, json.encodeToString(KeyFile(encrypted = true, data = codec.encode(json.encodeToString(secrets)))))
                keysUnreadable = false
            }
            writeAtomic(settingsFile, json.encodeToString(clean.copy(provider = onDisk)))
        } else {
            writeAtomic(settingsFile, json.encodeToString(clean))
        }
        return clean
    }

    /** The key to send: `${env:NAME}` references resolved, blank when unset. */
    fun resolveKey(raw: String): String {
        val match = REFERENCE.matchEntire(raw.trim()) ?: return raw.trim()
        return env(match.groupValues[1])?.trim().orEmpty()
    }

    private fun readKeys(): Map<String, String> {
        val codec = codec
        keysUnreadable = false
        if (codec == null || !keysFile.isFile) return emptyMap()
        return runCatching {
            val file = json.decodeFromString<KeyFile>(keysFile.readText())
            json.decodeFromString<Map<String, String>>(codec.decode(file.data))
        }.onFailure { keysUnreadable = true }.getOrDefault(emptyMap())
    }

    private fun stamp() = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))

    @Serializable
    private data class KeyFile(val encrypted: Boolean, val data: String)

    companion object {
        private val REFERENCE = Regex("""\$\{env:([A-Za-z_][A-Za-z0-9_]*)\}""") // braces escaped: Android's regex engine requires it

        fun isReference(value: String): Boolean = value.contains("\${")

        internal val json = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
            coerceInputValues = true
            explicitNulls = false
        }

        private fun decode(text: String): AppSettings {
            val settings = json.decodeFromString<AppSettings>(text)
            // Before Maia there was only an on/off switch, "vsEngine"; off meant free play.
            val play = json.parseToJsonElement(text).jsonObject["play"] as? JsonObject ?: return settings
            val wasFreePlay = "opponent" !in play && (play["vsEngine"] as? JsonPrimitive)?.booleanOrNull == false
            return if (wasFreePlay) settings.copy(play = settings.play.copy(opponent = Opponent.FREE_PLAY)) else settings
        }

        internal fun writeAtomic(file: File, content: String) {
            val tmp = File(file.parentFile, file.name + ".tmp")
            // Private from the start, so the content is never briefly readable by other users.
            tmp.delete()
            tmp.createNewFile()
            makePrivate(tmp)
            tmp.writeText(content)
            try {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.io.IOException) {
                // Windows refuses to replace a file another process holds open (antivirus, sync clients).
                file.writeText(content)
                makePrivate(file)
                tmp.delete()
            }
        }

        /** Owner-only access (chmod 600). Windows has no such permissions: there, the user folder is already private. */
        private fun makePrivate(file: File) {
            val view = Files.getFileAttributeView(file.toPath(), PosixFileAttributeView::class.java) ?: return
            runCatching { view.setPermissions(PosixFilePermissions.fromString("rw-------")) }
        }
    }
}

/** Windows DPAPI through JNA. */
object Dpapi {
    fun codecOrNull(): SecretCodec? {
        if (!System.getProperty("os.name").lowercase().contains("win")) return null
        return runCatching {
            val codec = object : SecretCodec {
                override fun encode(text: String): String =
                    Base64.getEncoder().encodeToString(com.sun.jna.platform.win32.Crypt32Util.cryptProtectData(text.toByteArray()))

                override fun decode(data: String): String =
                    String(com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(data)))
            }
            check(codec.decode(codec.encode("probe")) == "probe")
            codec
        }.getOrNull()
    }
}
