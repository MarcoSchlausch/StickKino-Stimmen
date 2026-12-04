package de.stickkino.voice

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Answers the system's "which voices are installed?" – one entry per installed language ("deu-DEU"). */
class CheckVoiceData : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val have = Voices.installedList(this).map { v ->
            val l = Locale(v.lang, v.country); "${l.isO3Language}-${l.isO3Country}"
        }.distinct()
        setResult(TextToSpeech.Engine.CHECK_VOICE_DATA_PASS, Intent()
            .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_AVAILABLE_VOICES, ArrayList(have))
            .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_UNAVAILABLE_VOICES, arrayListOf()))
        finish()
    }
}

/** The sample sentence the system settings play ("Beispiel anhören"), in the asked language. */
class GetSampleText : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val lang = Voices.lang2(intent?.getStringExtra("language")) ?: "de"
        setResult(TextToSpeech.LANG_AVAILABLE, Intent().putExtra("sampleText", MainActivity.SAMPLES[lang] ?: MainActivity.SAMPLES.getValue("en")))
        finish()
    }
}
