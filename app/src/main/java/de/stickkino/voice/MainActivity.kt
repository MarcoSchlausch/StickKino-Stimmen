package de.stickkino.voice

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The app's page on the TV: free space, the installed voices (sample, which one a language uses,
 * delete) and the voices that can be downloaded, with their size. German or English, after the
 * device's language; language names come from Android itself.
 */
class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val loader = Executors.newSingleThreadExecutor()
    private lateinit var col: LinearLayout
    private lateinit var status: TextView
    private val ui = Locale.getDefault()
    private val de = ui.language == "de"
    @Volatile private var track: AudioTrack? = null
    private var systemTts: TextToSpeech? = null
    /** The voice last heard on this page (for "speed" and "as in StickKino"). */
    private var testVoice: VoiceInfo = Voices.THORSTEN

    // the download running now
    @Volatile private var downloading: VoiceInfo? = null
    @Volatile private var cancel = false
    private var downloadButton: Button? = null

    private fun tr(german: String, english: String) = if (de) german else english

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(64), dp(32), dp(64), dp(40)) }
        status = text("", 17f, 0xFFFFD27A.toInt())
        setContentView(ScrollView(this).apply { setBackgroundColor(0xFF06101F.toInt()); addView(col) })
        Voices.forLang(this, "de")?.let { testVoice = it }
        render()
    }

    override fun onDestroy() {
        cancel = true
        stopTrack(); systemTts?.shutdown(); worker.shutdownNow(); loader.shutdownNow()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ page

    /** Builds the page anew (after a download, delete or choice) and keeps the focus where it was. */
    private fun render() {
        val focusTag = currentFocus?.tag
        (status.parent as? LinearLayout)?.removeView(status)
        col.removeAllViews()
        col.addView(text("StickKino Stimme", 30f, Color.WHITE, bold = true))
        col.addView(text(tr("Natürliche Stimmen (Piper) für das Vorlesen von Untertiteln – laufen ganz ohne Internet direkt auf diesem Gerät.",
            "Natural voices (Piper) for reading subtitles aloud – they run right on this device, without internet."), 16f, MUTED))
        col.addView(text(tr("In StickKino: Einstellungen › Untertitel vorlesen › Stimme „Gerät“ › „StickKino Stimme“.",
            "In StickKino: Settings › Read subtitles aloud › Voice \"Device\" › \"StickKino Stimme\"."), 16f, MUTED))

        val free = Voices.freeBytes(this); val used = Voices.usedBytes(this)
        col.addView(text(tr("Freier Speicher auf diesem Gerät: ${size(free)}  ·  heruntergeladene Stimmen belegen ${size(used)}",
            "Free storage on this device: ${size(free)}  ·  downloaded voices use ${size(used)}"), 17f, Color.WHITE).apply { setPadding(0, dp(12), 0, dp(4)) })

        col.addView(row(
            button(tr("Rechenkerne: ${PiperEngine.threads(this)}", "CPU cores: ${PiperEngine.threads(this)}"), "threads") {
                val i = PiperEngine.THREADS.indexOf(PiperEngine.threads(this))
                PiperEngine.setThreads(this, PiperEngine.THREADS[(i + 1) % PiperEngine.THREADS.size]); render()
            },
            button(tr("Geschwindigkeit messen", "Measure speed"), "bench") { benchmark(testVoice) },
            button(tr("Wie in StickKino testen", "Test as in StickKino"), "system") { viaSystem(testVoice) },
        ))
        col.addView(status)

        // installed
        col.addView(header(tr("Installierte Stimmen", "Installed voices")))
        for (v in Voices.installedList(this)) {
            val active = Voices.forLang(this, v.lang)?.id == v.id
            val buttons = mutableListOf(button("▶  " + tr("Probe", "Sample"), "play:${v.id}") { play(v) })
            // which voice speaks a language is always visible – also when it is the only one
            buttons += if (active) button("✓  " + tr("Aktiv für ", "Used for ") + langName(v.lang), "use:${v.id}") {}
                else button(tr("Für ", "Use for ") + langName(v.lang) + tr(" nutzen", ""), "use:${v.id}") { Voices.choose(this, v); render() }
            if (!v.builtIn) buttons += button(tr("Löschen", "Delete"), "del:${v.id}") { confirmDelete(v) }
            col.addView(voiceRow(v, buttons))
        }

        // to download, the device's language first
        col.addView(header(tr("Weitere Stimmen herunterladen", "Download more voices")))
        val missing = Voices.CATALOG.filter { !Voices.installed(this, it) }
        val langs = missing.map { it.lang }.distinct().sortedWith(compareBy({ it != ui.language }, { langName(it) }))
        if (langs.isEmpty()) col.addView(text(tr("Alle Stimmen sind installiert.", "All voices are installed."), 15f, MUTED))
        for (l in langs) {
            col.addView(text(langName(l), 18f, ACCENT, bold = true).apply { setPadding(0, dp(10), 0, dp(2)) })
            for (v in missing.filter { it.lang == l }) {
                val b = button(downloadLabel(v), "get:${v.id}") { onDownload(v) }
                if (downloading?.id == v.id) downloadButton = b
                col.addView(voiceRow(v, listOf(b)))
            }
        }
        // what happened to this app on this device (memory, why Android ended it) – readable without a computer
        col.addView(header(tr("Diagnose", "Diagnosis")))
        col.addView(text(diagnosis(), 14f, MUTED))

        col.addView(text(tr("Stimmen kommen aus der Piper-Sammlung (über Hugging Face). „Nicht kommerziell“ heißt: frei für private, kostenlose Nutzung.",
            "Voices come from the Piper collection (via Hugging Face). \"Non-commercial\" means: free for private use at no cost."), 13f, DIM).apply { setPadding(0, dp(18), 0, 0) })
        col.addView(text(NOTICE, 13f, DIM))

        // focus back where it was (or the first button)
        val target = focusTag?.let { col.findViewWithTag<View>(it) } ?: col.findViewWithTag("threads")
        target?.requestFocus()
    }

    private fun voiceRow(v: VoiceInfo, buttons: List<Button>) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(4), 0, dp(4))
        addView(text(describe(v), 16f, Color.WHITE).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        for (b in buttons) addView(b)
    }

    private fun describe(v: VoiceInfo): String {
        val place = Locale(v.lang, v.country).getDisplayCountry(ui)
        val gender = if (v.female) tr("weiblich", "female") else tr("männlich", "male")
        val quality = when (v.quality) {
            "x_low" -> tr("einfache Qualität", "basic quality"); "low" -> tr("mittlere Qualität", "fair quality")
            "medium" -> tr("gute Qualität", "good quality"); else -> tr("sehr gute Qualität", "very good quality")
        }
        val lic = v.license.replace("siehe Quelle", tr("siehe Quelle", "see source")).replace("unbekannt", tr("unbekannt", "unknown")) +
            if (v.nonCommercial) tr(", nicht kommerziell", ", non-commercial") else ""
        val built = if (v.builtIn) tr("  ·  eingebaut", "  ·  built in") else "  ·  ${size(v.bytes + if (v.dict in Voices.BUILT_IN_DICTS) 0 else v.dictBytes)}"
        return "${v.speaker} ($place)  ·  $gender  ·  $quality$built\n${tr("Lizenz", "Licence")}: $lic"
    }

    private fun langName(l: String) = Locale(l).getDisplayLanguage(ui).replaceFirstChar { it.titlecase(ui) }

    private fun downloadLabel(v: VoiceInfo) = "⬇  " + tr("Herunterladen", "Download") + " (${size(Voices.needed(this, v) - Voices.RESERVE)})"

    // ------------------------------------------------------------------ download / delete

    private fun onDownload(v: VoiceInfo) {
        val running = downloading
        if (running != null) {
            if (running.id == v.id) { cancel = true; setStatus(tr("Wird abgebrochen …", "Cancelling …")) }
            else setStatus(tr("Bitte warten, bis ${running.speaker} fertig geladen ist.", "Please wait until ${running.speaker} has finished."))
            return
        }
        val need = Voices.needed(this, v); val free = Voices.freeBytes(this)
        if (free < need) { noSpace(v, need, free); return }
        downloading = v; cancel = false
        downloadButton = col.findViewWithTag("get:${v.id}")
        setStatus(tr("Lade ${v.speaker} (${langName(v.lang)}) …", "Downloading ${v.speaker} (${langName(v.lang)}) …"))
        var lastPct = -1
        loader.execute {
            try {
                Voices.download(this, v, progress = { done, total ->
                    val pct = (done * 100 / total.coerceAtLeast(1)).toInt()
                    if (pct != lastPct) { lastPct = pct; runOnUiThread {
                        downloadButton?.text = tr("Abbrechen", "Cancel") + "  ·  $pct %  (${size(done)} / ${size(total)})"
                    } }
                }, cancelled = { cancel })
                runOnUiThread {
                    downloading = null; downloadButton = null
                    // the new language should speak with the new voice right away if none was chosen yet
                    if (Voices.installedList(this).count { it.lang == v.lang } == 1) Voices.choose(this, v)
                    render()
                    setStatus(tr("${v.speaker} ist installiert. Mit „Probe“ anhören.", "${v.speaker} is installed. Listen with \"Sample\"."))
                    col.findViewWithTag<View>("play:${v.id}")?.requestFocus()
                }
            } catch (e: Throwable) {
                Log.w("StickKinoStimme", "download ${v.id}: $e")
                runOnUiThread {
                    downloading = null; downloadButton = null
                    render()
                    when {
                        e is Voices.NoSpace -> noSpace(v, e.need, e.free)
                        e is InterruptedException -> setStatus(tr("Download abgebrochen.", "Download cancelled."))
                        e.message?.contains("ENOSPC") == true || e.message?.contains("No space", true) == true ->
                            noSpace(v, Voices.needed(this, v), Voices.freeBytes(this))
                        else -> setStatus(tr("Download fehlgeschlagen – Internetverbindung prüfen. (${e.message})",
                            "Download failed – check the internet connection. (${e.message})"))
                    }
                }
            }
        }
    }

    private fun noSpace(v: VoiceInfo, need: Long, free: Long) {
        setStatus(tr("Nicht genügend Speicher", "Not enough storage"))
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Nicht genügend Speicher", "Not enough storage"))
            .setMessage(tr("Für ${v.speaker} werden ${size(need - Voices.RESERVE)} gebraucht, dazu bleiben ${size(Voices.RESERVE)} für das System frei. " +
                "Frei sind nur ${size(free)}. Lösche eine andere Stimme oder Apps, die du nicht brauchst.",
                "${v.speaker} needs ${size(need - Voices.RESERVE)}, and ${size(Voices.RESERVE)} stay free for the system. " +
                "Only ${size(free)} are free. Delete another voice or apps you do not need."))
            .setPositiveButton("OK", null).show()
    }

    private fun confirmDelete(v: VoiceInfo) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Stimme löschen?", "Delete voice?"))
            .setMessage(tr("${v.speaker} (${langName(v.lang)}) wird vom Gerät gelöscht und gibt ${size(v.bytes)} frei. Du kannst sie jederzeit wieder herunterladen.",
                "${v.speaker} (${langName(v.lang)}) is removed from the device and frees ${size(v.bytes)}. You can download it again at any time."))
            .setPositiveButton(tr("Löschen", "Delete")) { _, _ ->
                stopTrack()
                worker.execute {
                    Voices.delete(this, v)
                    runOnUiThread {
                        if (testVoice.id == v.id) testVoice = Voices.forLang(this, "de") ?: Voices.THORSTEN
                        render(); setStatus(tr("${v.speaker} gelöscht.", "${v.speaker} deleted."))
                        col.findViewWithTag<View>("get:${v.id}")?.requestFocus()
                    }
                }
            }
            .setNegativeButton(tr("Abbrechen", "Cancel"), null).show()
    }

    // ------------------------------------------------------------------ listening

    private fun play(v: VoiceInfo) {
        stopTrack()
        testVoice = v
        setStatus(tr("${v.speaker} wird geladen und berechnet …", "Loading and computing ${v.speaker} …"))
        worker.execute {
            try {
                val text = SAMPLES[v.lang] ?: SAMPLES.getValue("en")
                var took = 0L
                val audio = PiperEngine.use(this, v) { tts ->
                    val t0 = System.currentTimeMillis()
                    tts.generate(text, 0, 1f).also { took = System.currentTimeMillis() - t0 }
                }
                val speech = audio.samples.size * 1000L / audio.sampleRate
                setStatus(tr("${v.speaker}: berechnet in $took ms für $speech ms Sprache.", "${v.speaker}: computed in $took ms for $speech ms of speech."))
                playPcm(PiperEngine.toPcm16(audio.samples), audio.sampleRate)
            } catch (e: Throwable) {
                Log.e("StickKinoStimme", "sample", e); setStatus(tr("Fehler: ", "Error: ") + e.message)
            }
        }
    }

    private fun playPcm(pcm: ByteArray, rate: Int) {
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size).build()
        t.write(pcm, 0, pcm.size)
        track = t
        t.play()
        while (track === t && t.playbackHeadPosition < pcm.size / 2) Thread.sleep(30)
        if (track === t) stopTrack()
    }

    /** The sample through Android's speech output – the same way StickKino and other apps use these voices. */
    private fun viaSystem(v: VoiceInfo) {
        stopTrack()
        setStatus(tr("Über die Android-Sprachausgabe …", "Through Android's speech output …"))
        val t0 = System.currentTimeMillis()
        systemTts?.shutdown()
        var tts: TextToSpeech? = null
        tts = TextToSpeech(this, { status ->
            val t = tts ?: return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) { setStatus(tr("Android-Sprachausgabe nicht erreichbar", "Android speech output not reachable")); return@TextToSpeech }
            t.language = Locale(v.lang, v.country)
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) { setStatus(tr("Spricht – erster Ton nach ${System.currentTimeMillis() - t0} ms.", "Speaking – first sound after ${System.currentTimeMillis() - t0} ms.")) }
                override fun onDone(id: String?) { setStatus(tr("Fertig über die Android-Sprachausgabe (${System.currentTimeMillis() - t0} ms).", "Done through Android's speech output (${System.currentTimeMillis() - t0} ms).")) }
                @Deprecated("old API") override fun onError(id: String?) { setStatus(tr("Fehler in der Android-Sprachausgabe", "Error in Android's speech output")) }
            })
            t.speak(SAMPLES[v.lang] ?: SAMPLES.getValue("en"), TextToSpeech.QUEUE_FLUSH, null, "sample")
        }, packageName)
        systemTts = tts
    }

    /** Typical subtitle lines: how long until a line is ready compared with how long it lasts. */
    private fun benchmark(v: VoiceInfo) {
        stopTrack()
        val lines = if (v.lang == "de") LINES_DE else (SAMPLES[v.lang] ?: SAMPLES.getValue("en")).split(Regex("(?<=[.!?。！？])\\s*")).filter { it.isNotBlank() }
        setStatus(tr("Messe ${v.speaker} mit ${lines.size} Zeilen …", "Measuring ${v.speaker} with ${lines.size} lines …"))
        worker.execute {
            try {
                var took = 0L; var speech = 0L; var worst = 0L
                PiperEngine.use(this, v) { tts ->
                    for (l in lines) {
                        val t0 = System.currentTimeMillis()
                        val a = tts.generate(l, 0, 1f)
                        val d = System.currentTimeMillis() - t0
                        took += d; speech += a.samples.size * 1000L / a.sampleRate; worst = maxOf(worst, d)
                    }
                }
                val n = lines.size
                val msg = tr("${v.speaker}: Ø ${took / n} ms pro Zeile, längste $worst ms – für ${speech / n} ms Sprache.",
                    "${v.speaker}: avg ${took / n} ms per line, longest $worst ms – for ${speech / n} ms of speech.")
                Log.i("StickKinoStimme", "benchmark ${v.id} ${PiperEngine.threads(this)} threads: $msg")
                setStatus(msg)
            } catch (e: Throwable) {
                Log.e("StickKinoStimme", "benchmark", e); setStatus(tr("Fehler: ", "Error: ") + e.message)
            }
        }
    }

    private fun stopTrack() {
        val t = track ?: return
        track = null
        runCatching { t.stop() }; t.release()
    }

    // ------------------------------------------------------------------ diagnosis

    private fun diagnosis(): String {
        val am = getSystemService(android.app.ActivityManager::class.java)
        val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val b = StringBuilder()
        b.append("${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} · " +
            android.os.Build.SUPPORTED_ABIS.joinToString(", ") + "\n")
        b.append(tr("Arbeitsspeicher: ${size(mi.totalMem)} gesamt, ${size(mi.availMem)} frei", "Memory: ${size(mi.totalMem)} total, ${size(mi.availMem)} free") +
            (if (mi.lowMemory) tr(" – knapp!", " – low!") else "") +
            tr(" · Grenze je App ${am.largeMemoryClass} MB", " · limit per app ${am.largeMemoryClass} MB") + "\n")
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val exits = runCatching { am.getHistoricalProcessExitReasons(packageName, 0, 6) }.getOrDefault(emptyList())
            if (exits.isEmpty()) b.append(tr("Keine Beendigungen gespeichert.", "No exits recorded."))
            else {
                b.append(tr("Zuletzt beendet:", "Last ended:"))
                val fmt = java.text.SimpleDateFormat("dd.MM. HH:mm:ss", ui)
                for (e in exits) b.append("\n  ${fmt.format(java.util.Date(e.timestamp))}  ${reason(e.reason)}" +
                    "  (${e.pss / 1024} MB)" + (e.description?.takeIf { it.isNotBlank() }?.let { " – ${it.take(80)}" } ?: ""))
            }
        } else b.append(tr("Beendigungsgründe zeigt Android erst ab Version 11.", "Exit reasons need Android 11 or newer."))
        val ev = Events.list(this)
        if (ev.isNotEmpty()) {
            b.append("\n\n" + tr("Letzte Ereignisse (neueste oben):", "Recent events (newest first):"))
            for (e in ev.take(20)) b.append("\n  $e")
        }
        return b.toString()
    }

    private fun reason(r: Int) = when (r) {
        android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> tr("Speicher knapp (vom System beendet)", "low memory (ended by the system)")
        android.app.ApplicationExitInfo.REASON_CRASH -> tr("Absturz", "crash")
        android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> tr("Absturz (Sprachbibliothek)", "crash (speech library)")
        android.app.ApplicationExitInfo.REASON_ANR -> tr("hing fest", "not responding")
        android.app.ApplicationExitInfo.REASON_SIGNALED -> tr("vom System beendet", "ended by the system")
        android.app.ApplicationExitInfo.REASON_USER_REQUESTED -> tr("beendet (Update oder manuell)", "ended (update or by hand)")
        android.app.ApplicationExitInfo.REASON_EXIT_SELF -> tr("selbst beendet", "ended itself")
        android.app.ApplicationExitInfo.REASON_DEPENDENCY_DIED -> tr("abhängige App beendet", "dependency ended")
        android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> tr("zu viel Rechenlast", "too much resource use")
        android.app.ApplicationExitInfo.REASON_OTHER -> tr("vom System beendet (sonstiges)", "ended by the system (other)")
        else -> tr("Grund $r", "reason $r")
    }

    // ------------------------------------------------------------------ helpers

    private fun setStatus(s: String) = runOnUiThread { status.text = s }

    private fun size(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(ui, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
        else -> String.format(ui, "%d MB", (bytes + (1 shl 19)) / (1024 * 1024))
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, size); setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(3), 0, dp(3))
    }

    private fun header(s: String) = text(s, 22f, Color.WHITE, bold = true).apply { setPadding(0, dp(22), 0, dp(6)) }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, dp(4))
        views.forEach { addView(it) }
    }

    private fun button(label: String, tag: String, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); setTextColor(Color.WHITE)
        this.tag = tag
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(0xFF2F7BFF.toInt()) })
            addState(intArrayOf(), GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(0xFF1B2740.toInt()) })
        }
        setPadding(dp(18), dp(8), dp(18), dp(8))
        minHeight = 0; minimumHeight = 0
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(12) }
        gravity = Gravity.CENTER
        isFocusable = true
        setOnClickListener { onClick() }
    }

    companion object {
        private val MUTED = 0xFFB8C4D8.toInt()
        private val DIM = 0xFF7F8BA0.toInt()
        private val ACCENT = 0xFF7FB2FF.toInt()

        /** Why Android ended this app, in German (for StickKino's diagnosis). */
        fun reasonDe(r: Int) = when (r) {
            android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "Speicher knapp (vom System beendet)"
            android.app.ApplicationExitInfo.REASON_CRASH -> "Absturz"
            android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "Absturz (Sprachbibliothek)"
            android.app.ApplicationExitInfo.REASON_ANR -> "hing fest"
            android.app.ApplicationExitInfo.REASON_SIGNALED -> "vom System beendet"
            android.app.ApplicationExitInfo.REASON_USER_REQUESTED -> "beendet (Update oder manuell)"
            android.app.ApplicationExitInfo.REASON_EXIT_SELF -> "selbst beendet"
            android.app.ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "abhängige App beendet"
            android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "zu viel Rechenlast"
            android.app.ApplicationExitInfo.REASON_OTHER -> "vom System beendet (sonstiges)"
            else -> "Grund $r"
        }

        val SAMPLES = mapOf(
            "de" to "Hallo! Ich bin die Stimme von StickKino. Ich lese dir die Untertitel vor, ganz ohne Internet.",
            "en" to "Hello! I am the voice of StickKino. I read the subtitles to you, without any internet.",
            "fr" to "Bonjour ! Je suis la voix de StickKino. Je te lis les sous-titres, sans Internet.",
            "es" to "¡Hola! Soy la voz de StickKino. Te leo los subtítulos, sin internet.",
            "it" to "Ciao! Sono la voce di StickKino. Ti leggo i sottotitoli, senza internet.",
            "pt" to "Olá! Sou a voz do StickKino. Leio as legendas para ti, sem internet.",
            "nl" to "Hallo! Ik ben de stem van StickKino. Ik lees de ondertitels voor, zonder internet.",
            "pl" to "Cześć! Jestem głosem StickKino. Czytam ci napisy, bez internetu.",
            "tr" to "Merhaba! Ben StickKino'nun sesiyim. Altyazıları sana internetsiz okurum.",
            "ru" to "Привет! Я голос StickKino. Я читаю тебе субтитры без интернета.",
            "zh" to "你好！我是 StickKino 的声音。我会为你朗读字幕，无需联网。",
        )
        private val LINES_DE = listOf(
            "Wir müssen hier weg, bevor es dunkel wird.",
            "Hast du das gehört?",
            "Ich weiß nicht, ob ich dir noch vertrauen kann, nach allem, was passiert ist.",
            "Komm sofort zurück!",
            "Das Schiff legt um Mitternacht ab. Wenn wir es verpassen, sitzen wir hier für Wochen fest.",
            "Danke.",
        )
        private const val NOTICE = "Free software under the GNU GPL v3 · sherpa-onnx (Apache-2.0), ONNX Runtime (MIT), eSpeak NG (GPL v3), " +
            "built-in voice \"Thorsten\" by Thorsten Müller (CC0)."
    }
}
