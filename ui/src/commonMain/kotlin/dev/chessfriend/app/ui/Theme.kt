package dev.chessfriend.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.chessfriend.analysis.MoveClass
import dev.chessfriend.app.BoardArrow

object Palette {
    val lightSquare = Color(0xFFEDD6B0)
    val darkSquare = Color(0xFFB88762)
    val lastMove = Color(0x66CDD26A)
    val selected = Color(0x8814551E)
    val check = Color(0xCCE0402F)
    val legalDot = Color(0x44000000)
    /** A step arrow with nowhere to go: greyed, yet still visible. */
    val stepDisabled = Color(0xFF7D736A)
    /** Behind the king that shows your colour: a neutral grey both white and black stand out on. */
    val sideTile = Color(0xFFB9B8B6)
    /** The board's rim, where captured pieces sit: darker than the dark squares, light enough for black pieces. */
    val boardRim = Color(0xFF7A5840)
    val fish = Color(0xFF8CC4DC)
    val fishTile = Color(0xFF24404D)
    val maia = Color(0xFFC3A6F2)
    val maiaTile = Color(0xFF3A2F50)
    /** A moment in a game review that no move class describes. */
    val turningPoint = Color(0xFFE0B97A)

    fun forArrow(kind: BoardArrow.Kind): Color = when (kind) {
        BoardArrow.Kind.PLAYED -> Color(0xFFE58F2A)
        BoardArrow.Kind.BETTER -> Color(0xFF4F9A34)
    }

    fun forClass(c: MoveClass): Color = when (c) {
        MoveClass.BEST -> Color(0xFF7FB65A)
        MoveClass.EXCELLENT -> Color(0xFF96BC4B)
        MoveClass.GOOD -> Color(0xFF9DB7A6)
        MoveClass.INACCURACY -> Color(0xFFE6B84C)
        MoveClass.MISTAKE -> Color(0xFFE58F2A)
        MoveClass.BLUNDER -> Color(0xFFDD4B39)
    }
}

// Every role is set explicitly so no Material default (purple) leaks into chips, sliders or menus.
private val scheme = darkColorScheme(
    primary = Color(0xFFE0B97A),
    onPrimary = Color(0xFF2B1E0E),
    primaryContainer = Color(0xFF5A4426),
    onPrimaryContainer = Color(0xFFF6E2C2),
    inversePrimary = Color(0xFF7A5A2E),
    secondary = Color(0xFFC9B79C),
    onSecondary = Color(0xFF2E2418),
    secondaryContainer = Color(0xFF4A3F33),
    onSecondaryContainer = Color(0xFFEFE2CF),
    tertiary = Color(0xFF9DB7A6),
    onTertiary = Color(0xFF1B2A21),
    tertiaryContainer = Color(0xFF34463B),
    onTertiaryContainer = Color(0xFFD6E8DC),
    background = Color(0xFF1C1A18),
    onBackground = Color(0xFFEAE3DA),
    surface = Color(0xFF1C1A18),
    onSurface = Color(0xFFEAE3DA),
    surfaceVariant = Color(0xFF2E2A27),
    onSurfaceVariant = Color(0xFFB8AFA5),
    surfaceTint = Color(0xFFE0B97A),
    inverseSurface = Color(0xFFEAE3DA),
    inverseOnSurface = Color(0xFF2B2724),
    surfaceBright = Color(0xFF3A3532),
    surfaceDim = Color(0xFF161412),
    surfaceContainerLowest = Color(0xFF141210),
    surfaceContainerLow = Color(0xFF211E1C),
    surfaceContainer = Color(0xFF262321),
    surfaceContainerHigh = Color(0xFF302C29),
    surfaceContainerHighest = Color(0xFF3A3532),
    outline = Color(0xFF6A6058),
    outlineVariant = Color(0xFF3D3733),
    scrim = Color(0xFF000000),
    error = Color(0xFFFF8A7A),
    onError = Color(0xFF3A0A04),
    errorContainer = Color(0xFF5C1D14),
    onErrorContainer = Color(0xFFFFDAD4),
)

// Squircle-ish rather than pill: Material buttons are fully round by default and ignore the theme's
// shape scale, so every button passes ButtonShape explicitly.
val ButtonShape = RoundedCornerShape(10.dp)
val TurnBadgeShape = RoundedCornerShape(10.dp)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(18.dp),
)

@Composable
fun ChessFriendTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme, shapes = shapes, content = content)
