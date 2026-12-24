package fr.hugoblanc.recorder

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun DictationPanel(
    state: DictationState,
    onDone: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRestart: () -> Unit,
    onOpenApp: () -> Unit,
) {
    Surface(color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, modifier = Modifier.glow()) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().height(112.dp)) {
                when (state) {
                    is DictationState.Listening -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Waveform(state.levels, Modifier.fillMaxWidth().height(72.dp))
                        // Redrawn with each level.
                        Text(clock((SystemClock.elapsedRealtime() - state.startedAt).toInt()), style = Mono)
                    }
                    DictationState.Sending -> CircularProgressIndicator()
                    is DictationState.Failed -> Text(
                        state.message,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().height(96.dp),
            ) {
                Box(Modifier.weight(1f)) {
                    TextButton(onClick = onCancel) { Text(if (state is DictationState.Failed) "Clavier" else "Annuler") }
                }
                when (state) {
                    is DictationState.Listening -> RecordButton(recording = true, onClick = onDone)
                    DictationState.Sending -> Text("Transcription", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    is DictationState.Failed -> when {
                        state.openApp -> Button(onClick = onOpenApp) { Text("Ouvrir Recorder") }
                        state.canRetry -> Button(onClick = onRetry) { Text("Réessayer") }
                        else -> Button(onClick = onRestart) { Text("Recommencer") }
                    }
                }
                Box(Modifier.weight(1f))
            }
        }
    }
}
