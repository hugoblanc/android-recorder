package fr.hugoblanc.recorder

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.delay

private const val MAX_LEVELS = 200
private const val TRANSCRIBED = "Transcrit"

@Composable
fun HomeScreen(onSettings: () -> Unit, onSearch: () -> Unit, onOpen: (File) -> Unit) {
    val context = LocalContext.current
    val state by RecorderService.state.collectAsState()
    val recording = state as? RecorderState.Recording
    val files = remember(recording?.file) { Recordings(context).list().filter { it != recording?.file } }
    var permissionDenied by remember { mutableStateOf(false) }

    val levels = remember(recording?.file) { mutableStateListOf<Float>() }
    LaunchedEffect(recording?.file) {
        if (recording != null) {
            RecorderService.level.collect {
                levels += it
                if (levels.size > MAX_LEVELS) levels.removeAt(0)
            }
        }
    }

    fun record() {
        permissionDenied = false
        RecorderService.start(context)
    }

    val askPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        // Without the notification permission recording still works.
        if (granted[Manifest.permission.RECORD_AUDIO] == true) record() else permissionDenied = true
    }

    fun toggle() {
        if (recording != null) {
            RecorderService.stop(context)
        } else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            record()
        } else {
            askPermissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
        }
    }

    val warning = when {
        recording?.silenced == true -> "Micro coupé : un appel ou une autre app l'utilise."
        permissionDenied -> "Le micro est nécessaire pour enregistrer."
        else -> (state as? RecorderState.Idle)?.error
    }

    Page { insets ->
        Column(
            modifier = Modifier.fillMaxSize().padding(insets),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Spacer(Modifier.weight(1f))
                if (files.isNotEmpty()) IconAction(R.drawable.ic_search, "Rechercher", onClick = onSearch)
                IconAction(R.drawable.ic_settings, "Réglages", onClick = onSettings)
            }
            Text(
                text = DateUtils.formatElapsedTime(elapsedSeconds(recording?.startedAt)),
                style = MaterialTheme.typography.displayLarge,
            )
            Waveform(
                levels = levels,
                modifier = Modifier.fillMaxWidth().height(120.dp).padding(vertical = 8.dp),
                silenced = recording?.silenced == true,
            )
            Text(
                text = warning ?: if (recording != null) "Enregistrement en cours" else "Prêt",
                color = if (warning != null) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Spacer(Modifier.height(24.dp))
            RecordButton(recording = recording != null, onClick = ::toggle)
            Spacer(Modifier.height(32.dp))

            HorizontalDivider()
            if (files.isEmpty()) {
                Text(
                    text = "Tes enregistrements apparaîtront ici.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            }
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                items(files, key = { it.name }) { file ->
                    RecordingRow(file = file, onOpen = { onOpen(file) })
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
fun RecordingRow(file: File, excerpt: String? = null, onOpen: () -> Unit) {
    val context = LocalContext.current
    val status by remember(file) { TranscribeWorker.status(context, file) }
        .collectAsState(TranscriptionStatus.None)
    val transcribed = remember(file, status) { Recordings(context).hasTranscript(file) }
    val titleChanges by Recordings.titleChanges.collectAsState()
    val title = remember(file, titleChanges) { Recordings(context).title(file) }
    val (label, color) = when {
        status is TranscriptionStatus.Waiting -> "En attente du réseau" to MaterialTheme.colorScheme.onSurfaceVariant
        status is TranscriptionStatus.Running -> "Transcription en cours" to MaterialTheme.colorScheme.primary
        status is TranscriptionStatus.Failed -> "Échec de la transcription" to MaterialTheme.colorScheme.error
        transcribed -> TRANSCRIBED to MaterialTheme.colorScheme.secondary
        else -> "Audio seul" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    var sharing by remember { mutableStateOf(false) }
    if (sharing) ShareSheet(file, onClose = { sharing = false })
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onLongClickLabel = "Partager", onLongClick = { sharing = true }, onClick = onOpen)
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title ?: startLabel(file), style = MaterialTheme.typography.titleMedium)
            if (title != null) {
                Text(
                    text = startLabel(file),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            // With a title, the green dot is enough to say so.
            if (excerpt != null || title == null || label != TRANSCRIBED) {
                Text(
                    text = excerpt ?: label,
                    color = if (excerpt == null) color else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (label == TRANSCRIBED) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(MaterialTheme.colorScheme.secondary, CircleShape)
                        .semantics { contentDescription = TRANSCRIBED },
                )
            }
            Text(clock(durationMs(file)), style = Mono, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun elapsedSeconds(startedAt: Long?): Long {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(startedAt) {
        while (startedAt != null) {
            now = SystemClock.elapsedRealtime()
            delay(250)
        }
    }
    return if (startedAt == null) 0 else ((now - startedAt) / 1000).coerceAtLeast(0)
}
