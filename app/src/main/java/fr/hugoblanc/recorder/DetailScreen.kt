package fr.hugoblanc.recorder

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File

/** One recording: listen, transcribe, read, share. */
@Composable
fun DetailScreen(file: File, onBack: () -> Unit, onMissingKey: () -> Unit) {
    val context = LocalContext.current
    val status by remember(file) { TranscribeWorker.status(context, file) }
        .collectAsState(TranscriptionStatus.None)
    val recordings = remember { Recordings(context) }
    // Incremented by every edit made here, to read the files again.
    var edits by remember { mutableIntStateOf(0) }
    val transcript = remember(file, status, edits) { recordings.transcript(file) }
    val titleChanges by Recordings.titleChanges.collectAsState()
    val customTitle = remember(file, titleChanges) { recordings.title(file) }
    val title = customTitle ?: startLabel(file)
    var dialog by remember { mutableStateOf<DetailDialog?>(null) }
    val recorderState by RecorderService.state.collectAsState()
    // Playing while recording would end up in the recording.
    val canPlay = recorderState is RecorderState.Idle
    val player = rememberPlayer(file)
    val busy = status is TranscriptionStatus.Waiting || status is TranscriptionStatus.Running

    fun transcribe() {
        if (ApiKey(context).read() == null) onMissingKey() else TranscribeWorker.enqueue(context, file)
    }

    when (val current = dialog) {
        null -> Unit
        DetailDialog.Title -> TitleDialog(
            initial = customTitle.orEmpty(),
            onSave = { recordings.setTitle(file, it) },
            onClose = { dialog = null },
        )
        DetailDialog.Delete -> ConfirmDialog(
            title = "Supprimer cet enregistrement ?",
            text = "L'audio et la transcription seront effacés de ce téléphone, sans retour possible.",
            action = "Supprimer",
            onConfirm = {
                player.pause()
                TranscribeWorker.cancel(context, file)
                recordings.delete(file)
                onBack()
            },
            onClose = { dialog = null },
        )
        DetailDialog.Retry -> ConfirmDialog(
            title = "Transcrire à nouveau ?",
            text = "Le nouveau texte remplacera celui-ci. Les noms donnés à la main seront perdus, " +
                "sauf ceux dont tu as retenu la voix.",
            action = "Transcrire",
            onConfirm = ::transcribe,
            onClose = { dialog = null },
        )
        is DetailDialog.Speaker -> SpeakerDialog(
            file = file,
            transcript = transcript,
            speaker = current.name,
            onSaved = { edits++ },
            onClose = { dialog = null },
        )
    }

    Page { insets ->
        Column(modifier = Modifier.fillMaxSize().padding(insets)) {
            TopBar(onBack) {
                IconAction(R.drawable.ic_edit, "Modifier le titre") { dialog = DetailDialog.Title }
                IconAction(R.drawable.ic_delete, "Supprimer") { dialog = DetailDialog.Delete }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            if (customTitle != null) {
                Text(
                    text = startLabel(file),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
            PlayerBar(player, durationMs(file), canPlay)
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            ) {
                OutlinedButton(
                    enabled = transcript != null && transcript.segments.isNotEmpty(),
                    onClick = { transcript?.let { shareText(context, title, it.text) } },
                    modifier = Modifier.weight(1f),
                ) { Text("Partager le texte") }
                OutlinedButton(
                    onClick = { shareAudio(context, file) },
                    modifier = Modifier.weight(1f),
                ) { Text("Partager l'audio") }
            }
            StatusLine(status)
            if (transcript == null) {
                Button(
                    enabled = !busy,
                    onClick = ::transcribe,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                ) { Text("Transcrire") }
            } else {
                HorizontalDivider(modifier = Modifier.padding(top = 16.dp))
                TranscriptText(
                    transcript = transcript,
                    positionMs = if (player.playing) player.positionMs else null,
                    canPlay = canPlay,
                    onPlayFrom = player::playFrom,
                    canRetry = !busy,
                    onRetry = { dialog = DetailDialog.Retry },
                    onSpeaker = { dialog = DetailDialog.Speaker(it) },
                )
            }
        }
    }
}

private sealed interface DetailDialog {
    data object Title : DetailDialog
    data object Delete : DetailDialog
    data object Retry : DetailDialog
    data class Speaker(val name: String) : DetailDialog
}

@Composable
private fun PlayerBar(player: Player, durationMs: Int, enabled: Boolean) {
    val slider = remember(durationMs) { SliderState(trackRange = 0f..maxOf(durationMs, 1).toFloat()) }
    LaunchedEffect(slider, player.positionMs) { slider.value = player.positionMs.toFloat() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
    ) {
        IconAction(
            icon = if (player.playing) R.drawable.ic_pause else R.drawable.ic_play,
            description = if (player.playing) "Pause" else "Écouter",
            enabled = enabled,
            onClick = player::toggle,
        )
        Slider(
            state = slider,
            onValueChange = { player.seek(it.toInt()) },
            enabled = enabled,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "${clock(player.positionMs)} / ${clock(durationMs)}",
            style = Mono,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    player.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 24.dp))
    }
}

@Composable
private fun StatusLine(status: TranscriptionStatus) {
    val (text, color) = when (status) {
        TranscriptionStatus.None -> return
        TranscriptionStatus.Waiting -> "En attente du réseau" to MaterialTheme.colorScheme.onSurfaceVariant
        TranscriptionStatus.Running -> "Transcription en cours" to MaterialTheme.colorScheme.primary
        is TranscriptionStatus.Failed ->
            (status.error ?: "Échec de la transcription") to MaterialTheme.colorScheme.error
    }
    Text(text, color = color, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp))
}

@Composable
private fun TranscriptText(
    transcript: Transcript,
    positionMs: Int?,
    canPlay: Boolean,
    onPlayFrom: (Int) -> Unit,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onSpeaker: (String) -> Unit,
) {
    val turns = remember(transcript) { transcript.turns }
    val speakers = remember(transcript) { transcript.segments.map { it.speaker }.distinct() }
    val current = positionMs?.let { ms -> turns.indexOfLast { it.start * 1000 <= ms } }

    LazyColumn(contentPadding = PaddingValues(vertical = 12.dp)) {
        if (turns.isEmpty()) {
            item { Text("Aucune parole détectée", modifier = Modifier.padding(24.dp)) }
        }
        items(turns.size) { index ->
            val turn = turns[index]
            val color = SpeakerColors[speakers.indexOf(turn.speaker) % SpeakerColors.size]
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = canPlay) { onPlayFrom((turn.start * 1000).toInt()) }
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = turn.speaker,
                        color = color,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.clickable(onClickLabel = "Renommer") { onSpeaker(turn.speaker) },
                    )
                    Text(
                        text = clock((turn.start * 1000).toInt()),
                        style = Mono,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = turn.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (index == current) color else Color.Unspecified,
                )
            }
        }
        item {
            TextButton(
                enabled = canRetry,
                onClick = onRetry,
                modifier = Modifier.padding(horizontal = 12.dp),
            ) { Text("Transcrire à nouveau") }
        }
    }
}

private fun shareText(context: Context, title: String, text: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, title)
        .putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null))
}

private fun shareAudio(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("audio/ogg")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // Lets the share sheet itself read the file for its preview.
    send.clipData = ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, null))
}
