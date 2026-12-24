package fr.hugoblanc.recorder

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // After a crash, the widget would still show a recording.
        RecordWidget.refresh(this)
        // Coming back to the app is a good time to try the Mac again.
        SyncWorker.enqueue(this)
        TitleWorker.enqueue(this)
        setContent { RecorderTheme { App() } }
    }
}

private sealed interface Screen {
    data object Home : Screen
    data object Settings : Screen
    data object Search : Screen
    data class Detail(val file: File) : Screen
}

@Composable
private fun App() {
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var history by remember { mutableStateOf(emptyList<Screen>()) }

    fun open(next: Screen) {
        history = history + screen
        screen = next
    }

    fun back() {
        screen = history.lastOrNull() ?: Screen.Home
        history = history.dropLast(1)
    }

    BackHandler(enabled = screen != Screen.Home, onBack = ::back)
    when (val current = screen) {
        Screen.Home -> HomeScreen(
            onSettings = { open(Screen.Settings) },
            onSearch = { open(Screen.Search) },
            onOpen = { open(Screen.Detail(it)) },
        )
        Screen.Settings -> SettingsScreen(onBack = ::back)
        Screen.Search -> SearchScreen(onBack = ::back, onOpen = { open(Screen.Detail(it)) })
        is Screen.Detail -> DetailScreen(
            file = current.file,
            onBack = ::back,
            onMissingKey = { open(Screen.Settings) },
        )
    }
}
