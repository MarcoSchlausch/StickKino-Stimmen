package de.stickkino.voice

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Lets StickKino manage the voices from its own settings – the same as this app's page: list,
 * download, delete, choose, listen, diagnosis. Called with ContentResolver.call(content://AUTHORITY, method, arg).
 * Only apps signed like this one may call (StickKino); everyone else gets a SecurityException.
 *
 * Methods: state · download(id) · cancel(id) · delete(id) · choose(id) · sample(id) · stop · threads(n) · diagnosis
 */
class Control : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = context!!
        checkCaller(ctx)
        val out = Bundle()
        when (method) {
            "state" -> out.putString("json", state(ctx).toString())
            "download" -> Voices.byId(arg)?.let { startDownload(ctx, it) }
            "cancel" -> arg?.let { jobs[it]?.cancelled = true }
            "delete" -> Voices.byId(arg)?.let { v -> Voices.delete(ctx, v); Events.add(ctx, "${v.id} in StickKino gelöscht") }
            "choose" -> Voices.byId(arg)?.takeIf { Voices.installed(ctx, it) }?.let { Voices.choose(ctx, it) }
            "sample" -> Voices.byId(arg)?.takeIf { Voices.installed(ctx, it) }?.let { sample(ctx, it) }
            "stop" -> stopSample()
            "threads" -> arg?.toIntOrNull()?.takeIf { it in PiperEngine.THREADS }?.let { PiperEngine.setThreads(ctx, it) }
            "diagnosis" -> out.putString("text", diagnosis(ctx))
            else -> throw IllegalArgumentException("unknown method $method")
        }
        return out
    }

    private fun checkCaller(ctx: Context) {
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid()) return
        if (ctx.packageManager.checkSignatures(uid, Process.myUid()) != PackageManager.SIGNATURE_MATCH)
            throw SecurityException("only StickKino may manage the voices")
    }

    // ------------------------------------------------------------------ state

    private fun state(ctx: Context): JSONObject {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val voices = JSONArray()
        for (v in Voices.CATALOG) {
            val installed = Voices.installed(ctx, v)
            voices.put(JSONObject().apply {
                put("id", v.id); put("lang", v.lang); put("country", v.country); put("speaker", v.speaker)
                put("female", v.female); put("quality", v.quality); put("bytes", v.bytes); put("license", v.license)
                put("nonCommercial", v.nonCommercial); put("builtIn", v.builtIn); put("installed", installed)
                put("active", installed && Voices.forLang(ctx, v.lang)?.id == v.id)
                put("need", Voices.needed(ctx, v))
                jobs[v.id]?.let { j ->
                    put("done", j.done); put("total", j.total)
                    j.error?.let { put("error", it) }
                    if (j.finished) jobs.remove(v.id, j)
                }
            })
        }
        return JSONObject().apply {
            put("version", pi.versionName); put("versionCode", pi.longVersionCode)
            put("free", Voices.freeBytes(ctx)); put("used", Voices.usedBytes(ctx)); put("reserve", Voices.RESERVE)
            put("threads", PiperEngine.threads(ctx)); put("cores", Runtime.getRuntime().availableProcessors())
            put("voices", voices)
        }
    }

    // ------------------------------------------------------------------ downloads

    private class Job(@Volatile var total: Long) {
        @Volatile var done = 0L
        @Volatile var cancelled = false
        @Volatile var finished = false
        @Volatile var error: String? = null
    }

    private fun startDownload(ctx: Context, v: VoiceInfo) {
        if (Voices.installed(ctx, v) || jobs[v.id]?.finished == false) return
        val job = Job(v.bytes)
        jobs[v.id] = job
        Events.add(ctx, "${v.id}: Download aus StickKino gestartet")
        loader.execute {
            try {
                Voices.download(ctx, v, { d, t -> job.done = d; if (t > 0) job.total = t }, { job.cancelled })
                Events.add(ctx, "${v.id} heruntergeladen")
            } catch (e: Voices.NoSpace) {
                job.error = "nospace"
            } catch (e: InterruptedException) {
                job.error = "cancelled"
            } catch (e: Exception) {
                Log.e("StickKinoStimme", "download", e)
                job.error = e.message ?: e.javaClass.simpleName
                Events.add(ctx, "${v.id}: Download fehlgeschlagen – ${job.error}")
            } finally {
                job.finished = true
            }
        }
    }

    // ------------------------------------------------------------------ listening

    private fun sample(ctx: Context, v: VoiceInfo) {
        stopSample()
        player.execute {
            try {
                val audio = PiperEngine.use(ctx, v) { it.generate(MainActivity.SAMPLES[v.lang] ?: MainActivity.SAMPLES.getValue("en"), 0, 1f) }
                val pcm = PiperEngine.toPcm16(audio.samples)
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(audio.sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size).build()
                t.write(pcm, 0, pcm.size)
                track = t; t.play()
                while (track === t && t.playbackHeadPosition < pcm.size / 2) Thread.sleep(30)
                if (track === t) stopSample()
            } catch (e: Throwable) {
                Log.e("StickKinoStimme", "sample", e); Events.add(ctx, "${v.id}: Probe fehlgeschlagen – ${e.message}")
            }
        }
    }

    private fun stopSample() {
        val t = track ?: return
        track = null
        runCatching { t.stop() }; t.release()
    }

    // ------------------------------------------------------------------ diagnosis

    private fun diagnosis(ctx: Context): String {
        val am = ctx.getSystemService(android.app.ActivityManager::class.java)
        val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        fun mb(b: Long) = "${(b + (1 shl 19)) / (1024 * 1024)} MB"
        val b = StringBuilder()
        b.append("${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} · " +
            android.os.Build.SUPPORTED_ABIS.joinToString(", ") + "\n")
        b.append("Arbeitsspeicher: ${mb(mi.totalMem)} gesamt, ${mb(mi.availMem)} frei" + (if (mi.lowMemory) " – knapp!" else "") +
            " · Grenze je App ${am.largeMemoryClass} MB" + (if (am.isLowRamDevice) " · Spargerät (Android Go)" else "") + "\n")
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val exits = runCatching { am.getHistoricalProcessExitReasons(ctx.packageName, 0, 6) }.getOrDefault(emptyList())
            val fmt = java.text.SimpleDateFormat("dd.MM. HH:mm:ss", java.util.Locale.GERMANY)
            if (exits.isEmpty()) b.append("Keine Beendigungen gespeichert.\n")
            else { b.append("Zuletzt beendet:\n"); for (e in exits) b.append("  ${fmt.format(java.util.Date(e.timestamp))}  ${MainActivity.reasonDe(e.reason)}  (${e.pss / 1024} MB)\n") }
        }
        val ev = Events.list(ctx)
        if (ev.isNotEmpty()) { b.append("Letzte Ereignisse (neueste oben):\n"); for (e in ev.take(20)) b.append("  $e\n") }
        return b.toString().trimEnd()
    }

    // ------------------------------------------------------------------ unused ContentProvider parts

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        const val AUTHORITY = "de.stickkino.voice.control"
        private val jobs = ConcurrentHashMap<String, Job>()
        private val loader = Executors.newSingleThreadExecutor { r -> Thread(r, "voice-download") }
        private val player = Executors.newSingleThreadExecutor { r -> Thread(r, "voice-sample") }
        @Volatile private var track: AudioTrack? = null
    }
}
