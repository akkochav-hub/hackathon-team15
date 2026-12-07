package il.isight.app.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Speaks Hebrew out loud (to the earphones, if connected).
 *
 * The phone needs a Hebrew voice: Settings > Text-to-speech > Google > install Hebrew.
 * [hebrewReady] tells whether it is there.
 */
class Speaker(context: Context) : TextToSpeech.OnInitListener {

    private val tts = TextToSpeech(context.applicationContext, this)
    private var ready = false
    private var pending: String? = null

    /** null = still starting, true = Hebrew works, false = no Hebrew voice on this phone. */
    var hebrewReady: Boolean? = null
        private set

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            hebrewReady = false
            return
        }
        val result = tts.setLanguage(Locale.forLanguageTag("he-IL"))
        hebrewReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
        ready = true
        pending?.let { say(it) }
        pending = null
    }

    /**
     * Says [text]. With [interrupt] (the default) it cuts off whatever is being said now,
     * so an urgent message is never stuck behind a long one.
     */
    fun say(text: String, interrupt: Boolean = true) {
        if (!ready) {
            pending = text
            return
        }
        val mode = if (interrupt) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        tts.speak(text, mode, null, "isight-${System.nanoTime()}")
    }

    fun shutdown() {
        tts.stop()
        tts.shutdown()
    }
}
