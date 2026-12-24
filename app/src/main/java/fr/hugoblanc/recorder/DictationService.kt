package fr.hugoblanc.recorder

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.media.MediaRecorder
import android.os.PersistableBundle
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

sealed interface DictationState {
    /** [levels] is what the microphone heard, oldest first. */
    data class Listening(val startedAt: Long, val levels: List<Float> = emptyList()) : DictationState

    data object Sending : DictationState

    /** [canRetry] when the audio is still there to be sent again. */
    data class Failed(val message: String, val canRetry: Boolean = false, val openApp: Boolean = false) : DictationState
}

/**
 * A keyboard without keys: listens, sends the audio to Mistral, types the answer
 * and gives way to the keyboard that opened it.
 */
class DictationService : InputMethodService(), LifecycleOwner, SavedStateRegistryOwner {
    // Compose needs these, and an input method does not provide them.
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val audio by lazy { File(cacheDir, "dictation.ogg") }
    private var recorder: MediaRecorder? = null
    private var meter: Job? = null
    private var sending: Job? = null

    /** Changes with the text field, so that a late answer is not typed into another one. */
    private var field = 0
    private var leaving = false
    private var state by mutableStateOf<DictationState>(DictationState.Sending)

    override fun onCreate() {
        super.onCreate()
        savedState.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    override fun onCreateInputView(): View {
        // Compose looks for the owners from the root of the window.
        window.window!!.decorView.let {
            it.setViewTreeLifecycleOwner(this)
            it.setViewTreeSavedStateRegistryOwner(this)
        }
        return ComposeView(this).apply {
            keepScreenOn = true
            setContent {
                RecorderTheme {
                    DictationPanel(
                        state = state,
                        onDone = ::finish,
                        onCancel = ::leave,
                        onRetry = ::send,
                        onRestart = ::listen,
                        onOpenApp = ::openApp,
                    )
                }
            }
        }
    }

    // The panel is short: never cover the text field with a full-screen editor in landscape.
    override fun onEvaluateFullscreenMode() = false

    override fun onStartInput(info: EditorInfo?, restarting: Boolean) {
        super.onStartInput(info, restarting)
        if (!restarting) field++
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        leaving = false
        if (isPassword(info.inputType)) {
            // Also when it is reached in the middle of a dictation.
            stopRecorder()
            state = DictationState.Failed("Pas de dictée dans un champ de mot de passe.")
            return
        }
        // Apps restart the input when their text changes: keep listening.
        if (recorder == null && sending?.isActive != true) listen()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    /**
     * The user went elsewhere. The microphone must not stay open unseen, nor open by itself
     * in the next text field. An answer on its way is waited for: [send] leaves after it.
     */
    override fun onWindowHidden() {
        super.onWindowHidden()
        if (sending?.isActive != true) leave()
    }

    override fun onDestroy() {
        // First: it still calls onFinishInputView, and nothing may follow DESTROYED.
        super.onDestroy()
        stopRecorder()
        scope.cancel()
        audio.delete()
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
    }

    private fun listen() {
        stopRecorder()
        val problem = when {
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ->
                "Autorise d'abord le micro dans Recorder."
            ApiKey(this).read() == null -> "Ajoute d'abord ta clé Mistral dans Recorder."
            else -> null
        }
        if (problem != null) {
            state = DictationState.Failed(problem, openApp = true)
            return
        }
        if (RecorderService.state.value is RecorderState.Recording) {
            state = DictationState.Failed("Un enregistrement est en cours.")
            return
        }
        val media = MediaRecorder(this)
        try {
            media.record(audio)
            media.setMaxDuration(MAX_MS)
            media.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) finish()
            }
            media.setOnErrorListener { _, what, extra ->
                stopRecorder()
                state = DictationState.Failed("Micro interrompu ($what, $extra).")
            }
            media.prepare()
            media.start()
        } catch (e: Exception) {
            Log.e(TAG, "Could not start listening", e)
            media.release()
            state = DictationState.Failed("Micro indisponible.")
            return
        }
        recorder = media
        state = DictationState.Listening(SystemClock.elapsedRealtime())
        meter = scope.launch {
            while (true) {
                delay(LEVEL_PERIOD_MS)
                val current = state as? DictationState.Listening ?: return@launch
                state = current.copy(levels = current.levels + toLevel(media.maxAmplitude))
            }
        }
    }

    /** False when nothing usable was recorded. */
    private fun stopRecorder(): Boolean {
        meter?.cancel()
        meter = null
        val media = recorder ?: return false
        recorder = null
        return try {
            media.stop()
            true
        } catch (e: RuntimeException) {
            // Thrown when stopped before any audio was written.
            Log.w(TAG, "Stopped without a valid file", e)
            false
        } finally {
            media.release()
        }
    }

    private fun finish() {
        val heard = (state as? DictationState.Listening ?: return).levels.any { it > SPEECH_LEVEL }
        if (stopRecorder() && heard) {
            send()
        } else {
            // Given silence, a transcription model may answer with words nobody said.
            state = DictationState.Failed("Je n'ai rien entendu.")
        }
    }

    private fun send() {
        val target = field
        val app = currentInputEditorInfo?.packageName
        state = DictationState.Sending
        sending = scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    val key = ApiKey(this@DictationService).read() ?: throw RejectedException("Clé Mistral manquante")
                    val vocabulary = Vocabulary(this@DictationService).read()
                    clean(MistralClient().dictate(audio, key, vocabulary), app, vocabulary, key)
                }
                audio.delete()
                if (text.isEmpty()) {
                    state = DictationState.Failed("Je n'ai rien entendu.")
                } else {
                    deliver(text, target)
                }
            } catch (e: IOException) {
                Log.w(TAG, "Dictation not sent", e)
                failed("Pas de réponse de Mistral. Vérifie le réseau.")
            } catch (e: RejectedException) {
                failed(e.message!!)
            } catch (e: JSONException) {
                // Its message would quote the dictation.
                Log.w(TAG, "Unexpected answer: ${e.javaClass.simpleName}")
                failed("Réponse de Mistral illisible.")
            }
        }
    }

    /** The raw text rather than nothing, if anything goes wrong. */
    private fun clean(raw: String, app: String?, vocabulary: List<String>, key: String): String {
        if (!DictationStyle.Switch(this).on || !DictationStyle.isWorthCleaning(raw)) return raw
        return try {
            val clean = MistralClient().clean(DictationStyle.message(raw), DictationStyle.prompt(app, vocabulary), key)
            if (DictationStyle.isFaithful(raw, clean)) clean else raw
        } catch (e: IOException) {
            Log.w(TAG, "Typed as heard", e)
            raw
        } catch (e: RejectedException) {
            // Their messages could quote the dictation.
            Log.w(TAG, "Typed as heard: ${e.javaClass.simpleName}")
            raw
        } catch (e: JSONException) {
            Log.w(TAG, "Typed as heard: ${e.javaClass.simpleName}")
            raw
        }
    }

    private fun failed(message: String) {
        state = DictationState.Failed(message, canRetry = true)
        if (!isInputViewShown) {
            Toast.makeText(this, "Dictée perdue : $message", Toast.LENGTH_LONG).show()
            leave()
        }
    }

    private fun deliver(text: String, target: Int) {
        val input = currentInputConnection
        if (target == field && isInputViewShown && input != null) {
            val before = input.getTextBeforeCursor(1, 0) ?: ""
            if (input.commitText(spaced(before, text), 1)) {
                leave()
                return
            }
        }
        // The text field is gone: typing now could land in the wrong conversation.
        val clip = ClipData.newPlainText("Dictée", text)
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        Toast.makeText(this, "Dictée copiée : colle-la où tu veux", Toast.LENGTH_LONG).show()
        leave()
    }

    /** Back to the keyboard that opened the panel. */
    private fun leave() {
        if (leaving) return
        leaving = true
        stopRecorder()
        sending?.cancel()
        if (!switchToPreviousInputMethod()) requestHideSelf(0)
    }

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        leave()
    }

    companion object {
        private const val TAG = "DictationService"
        private const val LEVEL_PERIOD_MS = 50L

        /** A dictation left open by mistake ends here, and is sent. */
        private const val MAX_MS = 10 * 60 * 1000

        /** About -40 dB: above a quiet room, below someone talking. */
        private const val SPEECH_LEVEL = 0.3f

        /** A space, unless the dictation starts the field or follows one. */
        fun spaced(before: CharSequence, text: String): String =
            if (before.isEmpty() || before.last().isWhitespace() || before.last() in "('’\"«") text else " $text"

        fun isPassword(inputType: Int): Boolean {
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            return when (inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_TEXT ->
                    variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else -> false
            }
        }
    }
}
