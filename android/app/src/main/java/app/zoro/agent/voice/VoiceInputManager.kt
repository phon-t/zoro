package app.zoro.agent.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import app.zoro.agent.actuator.PermissionHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

sealed class VoiceState {
    data object Idle : VoiceState()
    data object Listening : VoiceState()
    data class Partial(val text: String) : VoiceState()
    /** One clear message, shown once — never error spam. */
    data class Unavailable(val message: String) : VoiceState()
}

/**
 * Push-to-talk speech-to-text. Must be used from the main thread.
 */
class VoiceInputManager(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null
    private val _state = MutableStateFlow<VoiceState>(VoiceState.Idle)
    val state: StateFlow<VoiceState> = _state

    fun start(onFinalText: (String) -> Unit) {
        if (!PermissionHelper.isMicrophoneGranted(context)) {
            _state.value = VoiceState.Unavailable("Mic permission is off — you can type instead, or allow it in Settings › Voice.")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _state.value = VoiceState.Unavailable("Speech recognition isn't available on this phone — typing works fine.")
            return
        }
        stop()
        val rec = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { _state.value = VoiceState.Listening }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                _state.value = if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    VoiceState.Idle
                } else {
                    VoiceState.Unavailable("I couldn't hear that — try again or type it.")
                }
            }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                _state.value = VoiceState.Idle
                if (text.isNotBlank()) onFinalText(text)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isNotBlank()) _state.value = VoiceState.Partial(text)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        rec.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
        )
    }

    fun stop() {
        recognizer?.let { runCatching { it.cancel(); it.destroy() } }
        recognizer = null
        if (_state.value is VoiceState.Listening || _state.value is VoiceState.Partial) _state.value = VoiceState.Idle
    }

    fun clearMessage() {
        if (_state.value is VoiceState.Unavailable) _state.value = VoiceState.Idle
    }
}
