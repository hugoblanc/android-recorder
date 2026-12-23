package fr.hugoblanc.recorder

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    Page { insets ->
        Column(modifier = Modifier.fillMaxSize().padding(insets).imePadding()) {
            TopBar(onBack)
            Column(
                verticalArrangement = Arrangement.spacedBy(32.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                VoiceSection()
                HorizontalDivider()
                KeySection()
            }
        }
    }
}

@Composable
private fun VoiceSection() {
    val context = LocalContext.current
    val store = remember { OwnerVoice(context) }
    var sample by remember { mutableStateOf(store.read()) }
    var version by remember { mutableIntStateOf(0) }
    val name = rememberTextFieldState(sample?.name ?: "")
    val levels = remember { mutableStateListOf<Float>() }
    var recording by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val recorderState by RecorderService.state.collectAsState()

    fun record() {
        levels.clear()
        error = null
        recording = true
        // Leaving the screen cancels it, and the previous sample stays.
        scope.launch {
            try {
                store.record(name.text.toString()) { level -> scope.launch { levels += level } }
                sample = store.read()
                version++
            } catch (e: IOException) {
                error = e.message
            } finally {
                recording = false
            }
        }
    }

    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) record() else error = "Le micro est nécessaire pour enregistrer ta voix."
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Ma voix", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "Avec un extrait de ta voix, les prochaines transcriptions afficheront ton nom. " +
                "L'extrait est envoyé à Mistral avec chaque enregistrement.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            state = name,
            enabled = !recording,
            label = { Text("Ton nom") },
            modifier = Modifier.fillMaxWidth(),
        )
        if (recording) {
            Text(
                "Lis à voix haute, sans t'arrêter : « Bonjour, j'enregistre ma voix pour que mes réunions " +
                    "sachent qui parle. Je parle normalement, comme autour d'une table, jusqu'à la fin du décompte. »",
                style = MaterialTheme.typography.bodyLarge,
            )
            Waveform(levels, Modifier.fillMaxWidth().height(64.dp))
            Text("Encore ${(OwnerVoice.SECONDS - levels.size / 20).coerceAtLeast(0)} s", style = Mono)
        } else {
            Button(
                enabled = name.text.isNotBlank() && recorderState is RecorderState.Idle,
                onClick = { askMicrophone.launch(Manifest.permission.RECORD_AUDIO) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (sample == null) "Enregistrer ma voix (10 s)" else "Refaire l'extrait (10 s)") }
            sample?.let { current ->
                // A new take reuses the same file: start over with a new player.
                key(version) {
                    val player = rememberPlayer(current.wav)
                    Row {
                        TextButton(enabled = recorderState is RecorderState.Idle, onClick = player::toggle) {
                            Text(if (player.playing) "Pause" else "Écouter l'extrait")
                        }
                        TextButton(
                            onClick = {
                                player.pause()
                                store.delete()
                                sample = null
                            },
                        ) { Text("Supprimer") }
                    }
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun KeySection() {
    val context = LocalContext.current
    val store = remember { ApiKey(context) }
    var saved by remember { mutableStateOf(store.read() != null) }
    val input = rememberTextFieldState()

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Clé Mistral", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = if (saved) "Une clé est enregistrée sur ce téléphone." else "Nécessaire pour transcrire. Elle reste sur ce téléphone.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedSecureTextField(
            state = input,
            label = { Text(if (saved) "Remplacer la clé" else "Clé API") },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = input.text.isNotBlank(),
            onClick = {
                store.write(input.text.toString())
                input.edit { replace(0, length, "") }
                saved = true
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Enregistrer la clé") }
    }
}
