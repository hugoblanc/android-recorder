package fr.hugoblanc.recorder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ConfirmDialog(title: String, text: String, action: String, onConfirm: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = {
                    onClose()
                    onConfirm()
                },
            ) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Annuler") } },
    )
}

@Composable
fun TitleDialog(initial: String, onSave: (String) -> Unit, onClose: () -> Unit) {
    val input = rememberTextFieldState(initial)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Titre") },
        text = {
            OutlinedTextField(
                state = input,
                placeholder = { Text("Point produit avec Marie") },
                lineLimits = TextFieldLineLimits.SingleLine,
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(input.text.toString())
                    onClose()
                },
            ) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Annuler") } },
    )
}

/** Names a speaker in the whole transcript and, if asked, keeps their voice for the next ones. */
@Composable
fun SpeakerDialog(
    file: File,
    transcript: Transcript?,
    speaker: String,
    onSaved: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // A letter is a placeholder, not a name to edit.
    val input = rememberTextFieldState(if (speaker.length == 1) "" else speaker)
    var keepVoice by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val clip = remember(transcript, speaker) { transcript?.clipOf(speaker) }
    val isOwner = remember { Voices(context).owner()?.name == speaker }

    fun save() {
        val name = input.text.toString().trim()
        saving = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (keepVoice && clip != null) {
                        Voices(context).keep(name, extractWav(file, clip.start, clip.endInclusive))
                    }
                    transcript?.let { Recordings(context).saveTranscript(file, it.renamed(speaker, name)) }
                }
                onSaved()
                onClose()
            } catch (_: IOException) {
                error = "Impossible d'extraire cette voix. Décoche la case pour changer seulement le nom."
                saving = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Qui parle ?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    state = input,
                    label = { Text("Nom") },
                    lineLimits = TextFieldLineLimits.SingleLine,
                )
                if (!isOwner) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().toggleable(
                            value = keepVoice,
                            enabled = clip != null,
                            role = Role.Checkbox,
                            onValueChange = { keepVoice = it },
                        ),
                    ) {
                        Checkbox(checked = keepVoice, onCheckedChange = null, enabled = clip != null)
                        Text(
                            text = if (clip != null) {
                                "  Retenir sa voix, avec son accord"
                            } else {
                                "  Pas assez de parole pour retenir sa voix"
                            },
                        )
                    }
                    if (keepVoice) {
                        Text(
                            text = "Un extrait partira à Mistral avec chaque prochain enregistrement.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && input.text.isNotBlank(), onClick = ::save) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Annuler") } },
    )
}
