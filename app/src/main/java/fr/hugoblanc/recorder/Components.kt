package fr.hugoblanc.recorder

import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** A full screen on the lit background. */
@Composable
fun Page(content: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        modifier = Modifier.glow(),
        containerColor = Color.Transparent,
        // Cannot be deduced from a transparent container: text would be black.
        contentColor = MaterialTheme.colorScheme.onBackground,
        content = content,
    )
}

/** Newest level on the right. Without levels, a flat dotted line: nothing is being heard. */
@Composable
fun Waveform(levels: List<Float>, modifier: Modifier = Modifier, silenced: Boolean = false) {
    val idle = MaterialTheme.colorScheme.outline
    val alert = MaterialTheme.colorScheme.error
    Canvas(modifier) {
        val step = 6.dp.toPx()
        val count = (size.width / step).toInt()
        for (i in 0 until count) {
            val level = levels.getOrNull(levels.size - 1 - i)
            val x = size.width - (i + 0.5f) * step
            val half = (level ?: 0f) * size.height / 2
            val brush = when {
                level == null -> SolidColor(idle)
                silenced -> SolidColor(alert)
                else -> Brush.verticalGradient(WaveColors)
            }
            drawLine(
                brush = brush,
                start = Offset(x, size.height / 2 - half),
                end = Offset(x, size.height / 2 + half + 0.1f),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
                // Fades towards the past.
                alpha = if (level == null) 1f else 1f - 0.85f * i / count,
            )
        }
    }
}

/** A disc that turns into a square while recording. */
@Composable
fun RecordButton(recording: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else 0.3f)
    val inner by animateDpAsState(if (recording) 32.dp else 68.dp, label = "size")
    val corner by animateDpAsState(if (recording) 8.dp else 34.dp, label = "corner")
    val description = if (recording) "Arrêter" else "Enregistrer"
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(88.dp)
            .clip(CircleShape)
            .border(2.dp, color, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        Box(Modifier.size(inner).background(color, RoundedCornerShape(corner)))
    }
}

@Composable
fun IconAction(@DrawableRes icon: Int, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(icon), contentDescription = description)
    }
}

@Composable
fun TopBar(onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        IconAction(R.drawable.ic_back, "Retour", onClick = onBack)
        Spacer(Modifier.weight(1f))
        actions()
    }
}

/** Plays one file. Must be created with [rememberPlayer], which releases it. */
class Player(private val file: File) {
    private val media = MediaPlayer()
    private var prepared = false

    var playing by mutableStateOf(false)
        private set
    var positionMs by mutableIntStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun toggle() = if (playing) pause() else playFrom(positionMs)

    fun playFrom(ms: Int) {
        try {
            if (!prepared) {
                media.setDataSource(file.path)
                media.prepare()
                media.setOnCompletionListener {
                    playing = false
                    positionMs = 0
                }
                prepared = true
            }
            seek(ms)
            media.start()
            playing = true
            error = null
        } catch (e: IOException) {
            media.reset()
            error = "Lecture impossible : ${e.message}"
        }
    }

    fun seek(ms: Int) {
        positionMs = ms
        if (prepared) media.seekTo(ms.toLong(), MediaPlayer.SEEK_CLOSEST)
    }

    fun pause() {
        if (playing) media.pause()
        playing = false
    }

    fun refresh() {
        if (playing) positionMs = media.currentPosition
    }

    fun release() = media.release()
}

@Composable
fun rememberPlayer(file: File): Player {
    val player = remember(file) { Player(file) }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, player.playing) {
        while (player.playing) {
            player.refresh()
            delay(100)
        }
    }
    return player
}

/** Zero until known, or if the file cannot be read. */
@Composable
fun durationMs(file: File): Int {
    val duration by produceState(0, file) {
        value = withContext(Dispatchers.IO) {
            try {
                MediaMetadataRetriever().use {
                    it.setDataSource(file.path)
                    it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toInt() ?: 0
                }
            } catch (_: RuntimeException) {
                0
            }
        }
    }
    return duration
}

fun clock(ms: Int): String = DateUtils.formatElapsedTime(ms / 1000L)

/** The start time in the file name, as "Aujourd'hui, 18:47" or "23 décembre, 18:47". */
fun startLabel(file: File): String {
    val start = LocalDateTime.parse(file.nameWithoutExtension, DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"))
    val today = LocalDate.now()
    val day = when (start.toLocalDate()) {
        today -> "Aujourd'hui"
        today.minusDays(1) -> "Hier"
        else -> start.format(DateTimeFormatter.ofPattern("d MMMM", Locale.FRENCH))
    }
    return "$day, ${start.format(DateTimeFormatter.ofPattern("HH:mm"))}"
}
