package il.isight.nav.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Listens once, in Hebrew, and returns what was heard (several guesses, best first).
 * Plays a short beep when the microphone opens, so a blind user knows when to speak.
 * While the user speaks, the words recognized so far are passed to onPartial (shown on screen).
 * [stop] ends the listening early and keeps what was said.
 *
 * Google's recognizer understands Hebrew well, so we ask for it by name when it is installed.
 * Use from the main thread only.
 */
class Listener(private val context: Context) {

    private var recognizer: SpeechRecognizer? = null
    private var usingGoogle = false
    private var triedDefault = false
    private var beeper: ToneGenerator? = null
    private var lastPartial = ""

    val available: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(context) || googleService() != null

    private fun googleService(): ComponentName? {
        val services = context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        for (pkg in listOf("com.google.android.googlequicksearchbox", "com.google.android.tts")) {
            val s = services.firstOrNull { it.serviceInfo.packageName == pkg } ?: continue
            return ComponentName(s.serviceInfo.packageName, s.serviceInfo.name)
        }
        return null
    }

    private fun recognizer(): SpeechRecognizer {
        recognizer?.let { return it }
        val google = if (triedDefault) null else googleService()
        usingGoogle = google != null
        val r = if (google != null) {
            SpeechRecognizer.createSpeechRecognizer(context, google)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        recognizer = r
        return r
    }

    /**
     * Opens the microphone once. Exactly one of the callbacks is called.
     * [onFailed] gets a SpeechRecognizer.ERROR_* code (no speech, no match, network...).
     * [onPartial] gets the words heard so far, while the user is still speaking.
     * (Not named onResults/onError: those are the recognizer's own methods below.)
     */
    fun listen(onHeard: (List<String>) -> Unit, onFailed: (Int) -> Unit, onPartial: (String) -> Unit = {}) {
        recognizer?.cancel()
        val r = recognizer()
        var finished = false
        lastPartial = ""
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = beep()
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {
                if (finished) return
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull { it.isNotBlank() } ?: return
                lastPartial = text
                onPartial(text)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onError(error: Int) {
                if (finished) return
                finished = true
                // Google's recognizer refused (old version, no Hebrew...): try the phone's default once.
                val fallback = error == SpeechRecognizer.ERROR_CLIENT ||
                    error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                    error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                    error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED
                if (usingGoogle && !triedDefault && fallback) {
                    triedDefault = true
                    Handler(Looper.getMainLooper()).post {
                        destroy()
                        listen(onHeard, onFailed, onPartial)
                    }
                    return
                }
                // Stopped early, or the recognizer gave up at the end: keep what it already heard.
                if (lastPartial.isNotBlank() &&
                    (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                ) {
                    onHeard(listOf(lastPartial))
                    return
                }
                onFailed(error)
            }

            override fun onResults(results: Bundle?) {
                if (finished) return
                finished = true
                val guesses = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    .filter { it.isNotBlank() }
                when {
                    guesses.isNotEmpty() -> onHeard(guesses)
                    lastPartial.isNotBlank() -> onHeard(listOf(lastPartial))
                    else -> onFailed(SpeechRecognizer.ERROR_NO_MATCH)
                }
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "he-IL")
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "he-IL")
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        r.startListening(intent)
    }

    private fun beep() {
        try {
            val b = beeper ?: ToneGenerator(AudioManager.STREAM_MUSIC, 80).also { beeper = it }
            b.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
        } catch (e: RuntimeException) {
            // Some phones refuse a tone generator: the recognizer's own sound is enough.
        }
    }

    /** Ends the listening now: the recognizer still returns what it heard until here. */
    fun stop() {
        recognizer?.stopListening()
    }

    fun cancel() {
        recognizer?.cancel()
    }

    fun destroy() {
        recognizer?.destroy()
        recognizer = null
    }

    fun release() {
        destroy()
        beeper?.release()
        beeper = null
    }
}
