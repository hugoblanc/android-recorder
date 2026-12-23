package fr.hugoblanc.recorder

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import java.text.Normalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class Entry(val file: File, val text: String) {
    val searchable = normalize(text)
}

/** Looks in titles, dates, speakers and everything that was said. */
@Composable
fun SearchScreen(onBack: () -> Unit, onOpen: (File) -> Unit) {
    val context = LocalContext.current
    val query = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val entries by produceState(emptyList<Entry>()) {
        value = withContext(Dispatchers.IO) {
            val recordings = Recordings(context)
            recordings.list().map {
                Entry(it, listOfNotNull(recordings.title(it), startLabel(it), recordings.transcript(it)?.text).joinToString("\n"))
            }
        }
    }
    val wanted = normalize(query.text.toString().trim())
    val found = if (wanted.isEmpty()) emptyList() else entries.filter { wanted in it.searchable }

    Page { insets ->
        Column(modifier = Modifier.fillMaxSize().padding(insets).imePadding()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, end = 24.dp, top = 8.dp)) {
                IconAction(R.drawable.ic_back, "Retour", onClick = onBack)
                OutlinedTextField(
                    state = query,
                    placeholder = { Text("Un mot, un nom, une date") },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.weight(1f).focusRequester(focus),
                )
            }
            if (wanted.isNotEmpty() && found.isEmpty()) {
                Text(
                    text = "Aucun résultat",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            }
            LazyColumn(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                items(found, key = { it.file.name }) { entry ->
                    RecordingRow(entry.file, excerpt = excerpt(entry.text, wanted)) { onOpen(entry.file) }
                    HorizontalDivider()
                }
            }
        }
    }
}

/** Lower case without accents, of the same length as the text. */
fun normalize(text: String): String = buildString(text.length) {
    text.forEach { append(Normalizer.normalize(it.toString(), Normalizer.Form.NFD).first().lowercaseChar()) }
}

/** The words around the first match. */
fun excerpt(text: String, wanted: String): String {
    val at = normalize(text).indexOf(wanted)
    if (at < 0) return ""
    val start = (at - 25).coerceAtLeast(0)
    val end = (at + wanted.length + 30).coerceAtMost(text.length)
    val cut = text.substring(start, end).replace(Regex("\\s+"), " ").trim()
    return (if (start > 0) "…" else "") + cut + (if (end < text.length) "…" else "")
}
