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
        setContent { RecorderTheme { App() } }
    }
}

private sealed interface Screen {
    data object Home : Screen
    data object Settings : Screen
    data class Detail(val file: File) : Screen
}

@Composable
private fun App() {
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    // Settings can be opened from a recording: going back returns there.
    var previous by remember { mutableStateOf<Screen>(Screen.Home) }

    fun open(next: Screen) {
        previous = screen
        screen = next
    }

    fun back() {
        screen = if (screen == Screen.Settings) previous else Screen.Home
    }

    BackHandler(enabled = screen != Screen.Home, onBack = ::back)
    when (val current = screen) {
        Screen.Home -> HomeScreen(
            onSettings = { open(Screen.Settings) },
            onOpen = { open(Screen.Detail(it)) },
        )
        Screen.Settings -> SettingsScreen(onBack = ::back)
        is Screen.Detail -> DetailScreen(
            file = current.file,
            onBack = ::back,
            onMissingKey = { open(Screen.Settings) },
        )
    }
}
