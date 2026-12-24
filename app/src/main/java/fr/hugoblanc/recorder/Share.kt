package fr.hugoblanc.recorder

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File

/** Shares a recording straight from the list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSheet(file: File, onClose: () -> Unit) {
    val context = LocalContext.current
    val recordings = remember { Recordings(context) }
    val title = remember(file) { recordings.title(file) ?: startLabel(file) }
    val text = remember(file) { recordings.transcript(file)?.text.orEmpty() }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        ) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall)
            ShareButtons(
                onText = if (text.isEmpty()) {
                    null
                } else {
                    {
                        shareText(context, title, text)
                        onClose()
                    }
                },
                onAudio = {
                    shareAudio(context, file)
                    onClose()
                },
            )
        }
    }
}

/** [onText] is null while there is no text to share. */
@Composable
fun ShareButtons(onText: (() -> Unit)?, onAudio: () -> Unit, modifier: Modifier = Modifier) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = modifier.fillMaxWidth()) {
        if (onText != null) {
            Button(onClick = onText, modifier = Modifier.weight(1f)) { ShareLabel("Texte") }
        }
        Button(
            onClick = onAudio,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.outline,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            modifier = Modifier.weight(1f),
        ) { ShareLabel("Audio") }
    }
}

@Composable
private fun ShareLabel(what: String) {
    Icon(painterResource(R.drawable.ic_share), contentDescription = "Partager", modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(8.dp))
    Text(what)
}

fun shareText(context: Context, title: String, text: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, title)
        .putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null))
}

fun shareAudio(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("audio/ogg")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // Lets the share sheet itself read the file for its preview.
    send.clipData = ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, null))
}
