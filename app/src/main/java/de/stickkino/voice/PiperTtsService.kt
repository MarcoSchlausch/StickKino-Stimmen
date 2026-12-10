package de.stickkino.voice

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import android.util.Log
import java.util.Locale

/**
 * The Android speech output "StickKino Stimme": any app (StickKino, the system) can choose it like
 * Ivona or Google's voice. It speaks every language that has an installed voice; per language the
 * voice chosen on the app's page.
 */
class PiperTtsService : TextToSpeechService() {
    @Volatile private var stopped = false
    /** The language last asked for (two letters). */
    @Volatile private var current = "de"

    private fun prefs() = getSharedPreferences("voice", MODE_PRIVATE)

    override fun onCreate() {
        super.onCreate()
        current = prefs().getString("last_lang", "de") ?: "de"
        Events.add(this, "Sprachausgabe gestartet")
    }

    /** Loads [l]'s voice in the background, so the first line does not wait for it (about 10 s). */
    private fun preload(l: String) {
        val v = Voices.forLang(this, l) ?: return
        Thread({ runCatching { PiperEngine.use(this, v) {} }.onFailure { Log.e(TAG, "load", it); Events.add(this, "${v.id} nicht geladen: ${it.message}") } }, "voice-load").start()
    }

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        val l = Voices.lang2(lang) ?: return TextToSpeech.LANG_NOT_SUPPORTED
        val v = Voices.forLang(this, l) ?: return TextToSpeech.LANG_NOT_SUPPORTED
        val c = country?.uppercase().orEmpty()
        return if (c.isNotEmpty() && (c == v.country || c == iso3Country(v))) TextToSpeech.LANG_COUNTRY_AVAILABLE
        else TextToSpeech.LANG_AVAILABLE
    }

    override fun onGetLanguage(): Array<String> {
        val v = Voices.forLang(this, current) ?: return arrayOf("", "", "")
        return arrayOf(Locale(v.lang).isO3Language, iso3Country(v), "")
    }

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        val r = onIsLanguageAvailable(lang, country, variant)
        if (r < TextToSpeech.LANG_AVAILABLE) Events.add(this, "Sprache $lang-$country angefragt: keine Stimme installiert")
        else if (Voices.lang2(lang) != current) Events.add(this, "Sprache $lang-$country angefragt → ${Voices.lang2(lang)?.let { Voices.forLang(this, it)?.id }}")
        // an app chose this language (StickKino does before reading): get its voice ready now
        if (r >= TextToSpeech.LANG_AVAILABLE) Voices.lang2(lang)?.let { setCurrent(it); preload(it) }
        return r
    }

    private fun setCurrent(l: String) {
        if (l == current) return
        current = l
        prefs().edit().putString("last_lang", l).apply()
    }

    override fun onStop() { stopped = true }

    override fun onGetVoices(): List<Voice> = Voices.installedList(this).map { v ->
        Voice(v.id, Locale(v.lang, v.country), Voice.QUALITY_VERY_HIGH, Voice.LATENCY_NORMAL, false, emptySet())
    }
    override fun onIsValidVoiceName(name: String?) =
        if (Voices.byId(name)?.let { Voices.installed(this, it) } == true) TextToSpeech.SUCCESS else TextToSpeech.ERROR
    override fun onLoadVoice(name: String?): Int {
        val v = Voices.byId(name)?.takeIf { Voices.installed(this, it) } ?: return TextToSpeech.ERROR
        Voices.choose(this, v); setCurrent(v.lang)
        // newer Android chooses a language this way (not via onLoadLanguage): get the voice ready now,
        // or the first line waits for the loading (on slow devices 10–20 s)
        if (!PiperEngine.isLoaded(v)) { Events.add(this, "Stimme ${v.id} gewählt – wird vorgeladen"); preload(v.lang) }
        return TextToSpeech.SUCCESS
    }
    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?) =
        Voices.lang2(lang)?.let { Voices.forLang(this, it)?.id }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        stopped = false
        val text = request.charSequenceText?.toString() ?: ""
        val lang = Voices.lang2(request.language) ?: current
        val voice = Voices.forLang(this, lang)
        if (voice == null) {
            Events.add(this, "Zeile in ${request.language}-${request.country} abgelehnt: keine Stimme dafür")
            callback.error(TextToSpeech.ERROR_INVALID_REQUEST); return
        }
        setCurrent(lang)
        val speed = (request.speechRate / 100f).coerceIn(0.3f, 4f)
        val t0 = System.currentTimeMillis()
        var firstAudio = -1L
        var samplesOut = 0L
        var rate = 22050
        try {
            PiperEngine.use(this, voice) { tts ->
                rate = tts.sampleRate()
                if (callback.start(rate, AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) return@use
                if (text.isBlank()) return@use
                val max = callback.maxBufferSize
                // The native side calls invoke([F)Ljava/lang/Integer; by name – a plain Kotlin lambda is
                // compiled to a synthetic class without that exact method, so it has to be a real object.
                val sink = object : (FloatArray) -> Int {
                    override fun invoke(samples: FloatArray): Int {
                        if (stopped) return 0
                        if (firstAudio < 0) firstAudio = System.currentTimeMillis() - t0
                        samplesOut += samples.size
                        val pcm = PiperEngine.toPcm16(samples)
                        var off = 0
                        while (off < pcm.size) {
                            val n = minOf(max, pcm.size - off)
                            if (callback.audioAvailable(pcm, off, n) != TextToSpeech.SUCCESS) { stopped = true; return 0 }
                            off += n
                        }
                        return 1
                    }
                }
                tts.generateWithCallback(text, 0, speed, sink)
            }
        } catch (e: Throwable) {
            Log.e(TAG, "synth", e); Events.add(this, "${voice.id}: Fehler ${e.javaClass.simpleName}: ${e.message}")
            callback.error(TextToSpeech.ERROR_SYNTHESIS); return
        }
        val took = System.currentTimeMillis() - t0
        // only what stands out: slow lines and lines without sound
        if (!stopped && (samplesOut == 0L && text.isNotBlank() || took > 8000))
            Events.add(this, "${voice.id}: ${text.length} Zeichen in ${took / 1000.0} s → ${samplesOut * 1000 / rate} ms Ton")
        Log.i(TAG, "${voice.id}: ${text.length} chars → ${samplesOut * 1000 / rate} ms speech, first audio after $firstAudio ms, " +
            "all in ${System.currentTimeMillis() - t0} ms${if (stopped) " (stopped)" else ""}")
        callback.done()
    }

    private fun iso3Country(v: VoiceInfo) = runCatching { Locale(v.lang, v.country).isO3Country }.getOrDefault("")

    companion object { private const val TAG = "StickKinoStimme" }
}
