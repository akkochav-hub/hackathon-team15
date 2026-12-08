package il.isight.nav.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Speaks Hebrew out loud. One instance for the whole app (see ISightApp).
 *
 * [say] can call back when the sentence has been spoken: the app only opens the microphone
 * after it has finished talking, so it doesn't hear itself.
 *
 * Samsung's own voice engine often has no Hebrew: if so, we switch to Google's engine.
 */
class Speaker(context: Context) {

    companion object {
        private const val GOOGLE_TTS = "com.google.android.tts"
    }

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val callbacks = ConcurrentHashMap<String, () -> Unit>()
    private val counter = AtomicInteger()
    private val pending = ArrayList<Triple<String, Boolean, (() -> Unit)?>>()

    private var tts: TextToSpeech? = null
    private var ready = false
    private var broken = false
    private var triedGoogle = false
    private var gaveUpWaiting = false // the engine never finished starting: don't block the app

    /** null = still starting, true = Hebrew works, false = no Hebrew voice on this phone. */
    @Volatile
    var hebrewReady: Boolean? = null
        private set

    init {
        create(null)
        // Some phones (and fresh emulators) never finish starting the voice engine. The app waits
        // for each sentence to end before opening the microphone, so it must not wait forever.
        main.postDelayed({ if (!ready && !broken) giveUpWaiting() }, 6000)
    }

    private fun giveUpWaiting() {
        gaveUpWaiting = true
        if (hebrewReady == null) hebrewReady = false // shows the "no Hebrew voice" hint on screen
        val waiting = ArrayList(pending)
        pending.clear()
        for ((_, _, onDone) in waiting) onDone?.let { main.post(it) }
    }

    private fun create(engine: String?) {
        tts = if (engine == null) {
            TextToSpeech(app) { status -> main.post { onInit(status, engine) } }
        } else {
            TextToSpeech(app, { status -> main.post { onInit(status, engine) } }, engine)
        }
    }

    private fun onInit(status: Int, engine: String?) {
        val t = tts ?: return
        val hebrew = status == TextToSpeech.SUCCESS && t.setLanguage(Locale.forLanguageTag("he-IL")).let {
            it != TextToSpeech.LANG_MISSING_DATA && it != TextToSpeech.LANG_NOT_SUPPORTED
        }
        if (!hebrew && engine == null && !triedGoogle) {
            triedGoogle = true
            t.shutdown()
            create(GOOGLE_TTS)
            return
        }
        hebrewReady = hebrew
        if (status != TextToSpeech.SUCCESS) {
            broken = true
        } else {
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String) {}
                override fun onDone(utteranceId: String) = finished(utteranceId)

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String) = finished(utteranceId)
                override fun onError(utteranceId: String, errorCode: Int) = finished(utteranceId)

                // Cut off by a newer sentence: that flow was replaced, so no callback.
                override fun onStop(utteranceId: String, interrupted: Boolean) {
                    callbacks.remove(utteranceId)
                }
            })
            ready = true
            gaveUpWaiting = false
        }
        val waiting = ArrayList(pending)
        pending.clear()
        for ((text, interrupt, onDone) in waiting) say(text, interrupt, onDone)
    }

    private fun finished(id: String) {
        callbacks.remove(id)?.let { main.post(it) }
    }

    /**
     * Says [text]. With [interrupt] (the default) it cuts off whatever is being said now,
     * so an urgent message is never stuck behind a long one.
     */
    fun say(text: String, interrupt: Boolean = true, onDone: (() -> Unit)? = null) {
        if (broken) {
            onDone?.let { main.post(it) }
            return
        }
        val t = tts
        if (!ready || t == null) {
            if (gaveUpWaiting) {
                onDone?.let { main.post(it) }
                return
            }
            if (interrupt) pending.clear()
            pending.add(Triple(text, interrupt, onDone))
            return
        }
        val id = "isight-${counter.incrementAndGet()}"
        if (onDone != null) {
            callbacks[id] = onDone
            // Safety net: if the engine never reports the end of the sentence, go on anyway.
            main.postDelayed({ finished(id) }, 3000L + 110L * text.length)
        }
        val mode = if (interrupt) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        if (t.speak(text, mode, null, id) == TextToSpeech.ERROR) finished(id)
    }

    fun stop() {
        callbacks.clear()
        tts?.stop()
    }
}
