package fr.hugoblanc.recorder

import android.Manifest
import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.drawable.Icon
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
                OtherVoicesSection()
                VocabularySection()
                HorizontalDivider()
                DictationSection()
                HorizontalDivider()
                TileSection()
                HorizontalDivider()
                MacSection()
                HorizontalDivider()
                KeySection()
            }
        }
    }
}

@Composable
private fun VoiceSection() {
    val context = LocalContext.current
    val store = remember { Voices(context) }
    var sample by remember { mutableStateOf(store.owner()) }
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
                store.recordOwner(name.text.toString()) { level -> scope.launch { levels += level } }
                sample = store.owner()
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
            Text("Encore ${(Voices.SECONDS - levels.size / 20).coerceAtLeast(0)} s", style = Mono)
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
                                store.delete(current)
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
private fun OtherVoicesSection() {
    val context = LocalContext.current
    val store = remember { Voices(context) }
    var voices by remember { mutableStateOf(store.others()) }
    if (voices.isEmpty()) return

    Column {
        Text("Voix retenues", style = MaterialTheme.typography.headlineSmall)
        voices.forEach { voice ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(voice.name, modifier = Modifier.weight(1f))
                TextButton(
                    onClick = {
                        store.delete(voice)
                        voices = store.others()
                    },
                ) { Text("Oublier") }
            }
        }
    }
    HorizontalDivider()
}

@Composable
private fun DictationSection() {
    val context = LocalContext.current
    val switch = remember { DictationStyle.Switch(context) }
    var on by remember { mutableStateOf(switch.on) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Dictée", style = MaterialTheme.typography.headlineSmall)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth().toggleable(value = on, role = Role.Switch) {
                on = it
                switch.on = it
            },
        ) {
            Text(
                text = "Enlever les hésitations et adapter le ton à l'app où tu dictes. " +
                    "Sans ça, le texte est écrit comme tu l'as dit.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = on, onCheckedChange = null)
        }
    }
}

@Composable
private fun VocabularySection() {
    val context = LocalContext.current
    val store = remember { Vocabulary(context) }
    var saved by remember { mutableStateOf(store.read()) }
    val input = rememberTextFieldState(saved.joinToString("\n"))

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Vocabulaire", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "Noms propres et termes à bien orthographier, un par ligne (${Vocabulary.MAX_TERMS} au maximum).",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            state = input,
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 8),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = Vocabulary.parse(input.text.toString()) != saved,
            onClick = {
                store.write(input.text.toString())
                saved = store.read()
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Enregistrer le vocabulaire") }
    }
}

@Composable
private fun TileSection() {
    val context = LocalContext.current
    val label = stringResource(R.string.tile_label)
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Démarrage rapide", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "Un widget sur l'écran d'accueil ou un bouton dans les réglages rapides, pour enregistrer en un geste.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = {
                AppWidgetManager.getInstance(context)
                    .requestPinAppWidget(ComponentName(context, RecordWidget::class.java), null, null)
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Ajouter le widget") }
        OutlinedButton(
            onClick = {
                context.getSystemService(StatusBarManager::class.java).requestAddTileService(
                    ComponentName(context, RecordTile::class.java),
                    label,
                    Icon.createWithResource(context, R.drawable.ic_mic),
                    context.mainExecutor,
                ) {}
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Ajouter aux réglages rapides") }
    }
}

@Composable
private fun MacSection() {
    val context = LocalContext.current
    val status by remember { SyncWorker.status(context) }.collectAsState(SyncStatus.Done)
    val paired = remember(status) { MacLink.read(context) != null }
    val waiting = remember(status) { Recordings(context).unsent().size }
    val failure = status as? SyncStatus.Failed

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Mac", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = when {
                !paired -> "Pas encore relié. Branche le téléphone au Mac et lance scripts/pair-mac.sh."
                failure != null -> failure.error ?: "Envoi impossible"
                waiting == 0 -> "Relié. Toutes les transcriptions sont sur le Mac."
                else -> "Relié. En attente du Mac : $waiting. L'envoi reprend tout seul."
            },
            color = if (paired && failure != null) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        if (paired && waiting > 0) {
            OutlinedButton(onClick = { SyncWorker.enqueue(context) }, modifier = Modifier.fillMaxWidth()) {
                Text("Envoyer maintenant")
            }
        }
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
