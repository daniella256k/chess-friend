package dev.chessfriend.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chessfriend.app.AppController

/** Facts about this build, read from resources so desktop and Android show the same. */
object AppInfo {
    const val REPO_URL = "https://github.com/daniella256k/chess-friend"

    /** From gradle.properties (chessfriend.version), via a generated resource. */
    val version: String by lazy { resourceText("chess-friend/version.txt")?.trim() ?: "dev" }

    /** The GNU GPL v3, the app's license, shipped with it as the license requires. */
    val gplText: String by lazy { resourceText("licenses/GPL-3.0.txt") ?: "See https://www.gnu.org/licenses/gpl-3.0.html" }

    /** The GNU AGPL v3, the license of the Maia network that ships with the app. */
    val agplText: String by lazy { resourceText("licenses/AGPL-3.0.txt") ?: "See https://www.gnu.org/licenses/agpl-3.0.html" }

    val onnxRuntimeLicense: String by lazy { resourceText("licenses/onnxruntime-MIT.txt") ?: "See https://github.com/microsoft/onnxruntime/blob/main/LICENSE" }

    private fun resourceText(path: String): String? =
        AppInfo::class.java.classLoader?.getResourceAsStream(path)?.bufferedReader()?.use { it.readText() }
}

/** One part of the app and where it comes from. */
private data class Credit(val name: String, val what: String, val license: String, val url: String)

/**
 * The Settings "About" tab: version, source code and the credits and licenses
 * of what the app is built from. Giving the app to others under the GPL means
 * saying so, shipping the license text and pointing to the source: this does all three.
 */
@Composable
internal fun AboutTab(controller: AppController) {
    val credits = listOf(
        Credit(
            "Stockfish",
            if (controller.bundledEngine) "The chess engine, included in this app (version 19)." else "The chess engine the app runs; you install it yourself.",
            "GPL-3.0",
            if (controller.bundledEngine) "https://github.com/official-stockfish/Stockfish/tree/sf_19" else "https://github.com/official-stockfish/Stockfish",
        ),
        Credit("Maia-3", "The human-like opponent: a neural network (5M size) by the University of Toronto's CSSLab.", "AGPL-3.0", "https://github.com/CSSLab/maia3"),
        Credit("Maia-3 ONNX", "Maia-3 converted to the ONNX format by bqrio, included unchanged.", "AGPL-3.0", "https://huggingface.co/bqrio/maia3-onnx"),
        Credit("ONNX Runtime", "Runs Maia. Copyright (c) Microsoft Corporation.", "MIT", "https://github.com/microsoft/onnxruntime"),
        Credit("mpchess pieces", "Piece set by Maxime Chupin, as distributed with Lichess.", "GPL-3.0-or-later", "https://github.com/lichess-org/lila/tree/master/public/piece/mpchess"),
        Credit("Opening names", "The Lichess opening list.", "CC0-1.0", "https://github.com/lichess-org/chess-openings"),
        Credit("chesslib", "Chess rules and move generation.", "Apache-2.0", "https://github.com/bhlangonijr/chesslib"),
        Credit("Kotlin, Compose Multiplatform, Ktor, OkHttp, kotlinx", "The language, UI toolkit and networking.", "Apache-2.0", "https://kotlinlang.org"),
        Credit("Multiplatform Markdown Renderer", "Formats the coach's replies.", "Apache-2.0", "https://github.com/mikepenz/multiplatform-markdown-renderer"),
    )

    Row(verticalAlignment = Alignment.CenterVertically) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val logo = remember(density) { loadLogo(density) }
        androidx.compose.foundation.Image(logo, null, Modifier.size(56.dp))
        Spacer(Modifier.width(14.dp))
        Column {
            Text("Chess Friend", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("Version ${AppInfo.version}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Text("A chess tutor: play Stockfish or the human-like Maia, while Stockfish analyses every move and an AI coach explains it in plain words.", fontSize = 14.sp)

    Section("Source code")
    Text("Chess Friend is free software under the GNU General Public License v3 or later. You can use, study, share and change it; the full source is on GitHub.", fontSize = 13.sp)
    Link(AppInfo.REPO_URL)

    Section("Built with")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        credits.forEach { c ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        c.license, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Text(c.what, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Link(c.url)
            }
        }
    }

    Section("Licenses")
    LicenseText("GNU General Public License v3") { AppInfo.gplText }
    LicenseText("GNU Affero General Public License v3 (Maia-3)") { AppInfo.agplText }
    LicenseText("MIT License (ONNX Runtime)") { AppInfo.onnxRuntimeLicense }
}

/** A license's name; a click opens its full text below it. */
@Composable
private fun LicenseText(name: String, text: () -> String) {
    var open by remember { mutableStateOf(false) }
    Text(
        "${if (open) "▾" else "▸"} $name",
        Modifier.clickable { open = !open }.padding(vertical = 4.dp),
        fontSize = 14.sp, color = MaterialTheme.colorScheme.primary,
    )
    if (open) {
        SelectionContainer {
            Text(text(), fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 15.sp)
        }
    }
}

@Composable
private fun Section(title: String) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(title.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun Link(url: String) {
    val uri = LocalUriHandler.current
    Text(
        url.removePrefix("https://"),
        Modifier.clickable { runCatching { uri.openUri(url) } }.padding(vertical = 2.dp),
        fontSize = 13.sp, color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline,
    )
}
