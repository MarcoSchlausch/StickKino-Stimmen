package de.stickkino.voice

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File

/**
 * The loaded Piper voice (via sherpa-onnx) – one at a time, shared by the speech service and the
 * app's page. [use] holds a lock, so a voice is never swapped or freed while it speaks.
 * eSpeak's pronunciation data must be real files: the built-in part is copied out once, the
 * dictionaries of downloaded voices are put next to it.
 */
object PiperEngine {
    private const val TAG = "StickKinoStimme"
    val THREADS = listOf(1, 2, 3, 4)

    private var tts: OfflineTts? = null
    @Volatile private var loadedKey: String? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("voice", Context.MODE_PRIVATE)
    fun threads(ctx: Context) = prefs(ctx).getInt("threads", 4)
    fun setThreads(ctx: Context, n: Int) = prefs(ctx).edit().putInt("threads", n).apply()

    /** Runs [block] with [voice] loaded (loading it first if needed – about 8 s). */
    @Synchronized
    fun <T> use(ctx: Context, voice: VoiceInfo, block: (OfflineTts) -> T): T = block(load(ctx.applicationContext, voice))

    /** Whether [voice] is the one loaded now (no lock: only a hint). */
    fun isLoaded(voice: VoiceInfo) = loadedKey?.startsWith(voice.id + "/") == true

    /** A deleted voice must not stay loaded. */
    @Synchronized
    fun forget(voice: VoiceInfo) {
        if (loadedKey?.startsWith(voice.id + "/") == true) { tts?.release(); tts = null; loadedKey = null }
    }

    private fun load(app: Context, voice: VoiceInfo): OfflineTts {
        val threads = threads(app)
        val key = "${voice.id}/$threads"
        tts?.let { if (loadedKey == key) return it }
        tts?.release(); tts = null; loadedKey = null
        Events.add(app, "lade ${voice.id} …")
        val t0 = System.currentTimeMillis()
        val espeak = espeakData(app)
        val t = if (voice.builtIn) {
            // sherpa-onnx aborts the whole process on a missing file – check first
            for (f in listOf("model.onnx", "tokens.txt"))
                check(app.assets.list(voice.assetDir!!)?.contains(f) == true) { "${voice.assetDir}/$f fehlt" }
            OfflineTts(app.assets, config("${voice.assetDir}/model.onnx", "${voice.assetDir}/tokens.txt", espeak, threads))
        } else {
            val d = Voices.dir(app, voice)
            val model = File(d, "model.onnx"); val tokens = File(d, "tokens.txt")
            check(model.isFile && tokens.isFile) { "${voice.id} ist nicht vollständig" }
            OfflineTts(null, config(model.path, tokens.path, espeak, threads))
        }
        Events.add(app, "${voice.id} geladen in ${(System.currentTimeMillis() - t0) / 1000.0} s ($threads Kerne)")
        tts = t; loadedKey = key
        return t
    }

    private fun config(model: String, tokens: String, espeak: File, threads: Int) = OfflineTtsConfig(
        model = OfflineTtsModelConfig(
            vits = OfflineTtsVitsModelConfig(model = model, tokens = tokens, dataDir = espeak.absolutePath),
            numThreads = threads,
            provider = "cpu",
        ),
        maxNumSentences = 1,
    )

    /** eSpeak NG's data as files: the built-in part copied once per app version, plus downloaded dictionaries. */
    private fun espeakData(ctx: Context): File {
        val dir = File(ctx.filesDir, "espeak-ng-data")
        val version = ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime.toString()
        val stamp = File(ctx.filesDir, "espeak.version")
        if (!(dir.isDirectory && stamp.exists() && stamp.readText() == version)) {
            dir.deleteRecursively()
            copyAssets(ctx, "espeak-ng-data", dir)
            stamp.writeText(version)
        }
        for (d in Voices.downloadedDicts(ctx)) {
            val target = File(dir, d.name)
            if (!target.isFile || target.length() != d.length()) d.copyTo(target, overwrite = true)
        }
        return dir
    }

    private fun copyAssets(ctx: Context, path: String, to: File) {
        val children = ctx.assets.list(path) ?: emptyArray()
        if (children.isEmpty()) {
            to.parentFile?.mkdirs()
            ctx.assets.open(path).use { i -> to.outputStream().use { o -> i.copyTo(o) } }
        } else {
            to.mkdirs()
            for (c in children) copyAssets(ctx, "$path/$c", File(to, c))
        }
    }

    /** Float samples (−1…1) as 16-bit little-endian PCM. */
    fun toPcm16(samples: FloatArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val v = (samples[i].coerceIn(-1f, 1f) * 32767f).toInt()
            out[2 * i] = v.toByte(); out[2 * i + 1] = (v shr 8).toByte()
        }
        return out
    }
}
