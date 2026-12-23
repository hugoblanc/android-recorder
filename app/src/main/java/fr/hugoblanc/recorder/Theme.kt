package fr.hugoblanc.recorder

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * The theme shared with Whisper Voice and Meet Transcriber: near-black, cream text,
 * one orange for what is live, and a warm glow behind the page. Always dark.
 */
private val Ink = Color(0xFF09080C)
private val Panel = Color(0xFF16141B)
private val Line = Color(0xFF26232B)
private val Cream = Color(0xFFF4ECDE)
private val CreamDim = Color(0xFF9B958F)
private val Accent = Color(0xFFFF6A3A)
private val Ember = Color(0xFFFF8D5A)
private val Green = Color(0xFF5ED66A)

/** Must not be mistaken for the accent: it says that something is wrong. */
private val Alert = Color(0xFFFF5470)

/** Bars of the waveform, from top to bottom. */
val WaveColors = listOf(Color(0xFFFF9A6C), Accent, Color(0xFFD14020))

/** In order of appearance. */
val SpeakerColors = listOf(Ember, Color(0xFF8FC7FF), Color(0xFFF2CF63), Color(0xFFD7A6FF), Color(0xFF7FDDB0))

/** The page background, lit from the top left and from below. */
fun Modifier.glow(): Modifier = drawBehind {
    drawRect(Ink)
    fun light(center: Offset, radius: Float, alpha: Float) = drawRect(
        Brush.radialGradient(listOf(Accent.copy(alpha = alpha), Color.Transparent), center, radius),
    )
    light(Offset(size.width * 0.15f, 0f), size.width * 1.1f, 0.15f)
    light(Offset(size.width * 0.5f, size.height), size.width * 0.9f, 0.10f)
}

/** Times and measures, so that digits do not shift as they change. */
val Mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, letterSpacing = 0.5.sp)

@Composable
fun RecorderTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = Color.White,
            // Done, succeeded.
            secondary = Green,
            onSecondary = Ink,
            background = Ink,
            onBackground = Cream,
            surface = Ink,
            onSurface = Cream,
            surfaceContainer = Panel,
            surfaceContainerHighest = Panel,
            surfaceVariant = Panel,
            onSurfaceVariant = CreamDim,
            outline = Line,
            outlineVariant = Line,
            error = Alert,
            onError = Ink,
        ),
        typography = Typography(
            displayLarge = TextStyle(
                fontWeight = FontWeight.Thin,
                fontSize = 84.sp,
                letterSpacing = (-2).sp,
                fontFeatureSettings = "tnum",
            ),
            headlineSmall = TextStyle(fontWeight = FontWeight.Light, fontSize = 28.sp, lineHeight = 34.sp),
            titleMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 17.sp, lineHeight = 24.sp),
            bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 26.sp),
            bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
        ),
        content = content,
    )
}
