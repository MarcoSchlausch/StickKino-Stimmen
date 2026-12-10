package de.stickkino.voice

import android.content.Context
import android.os.StatFs
import android.util.Log
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * A Piper voice. [id] is its name in the Piper collection ("de_DE-kerstin-low"); downloaded voices
 * come from sherpa-onnx's copy on Hugging Face, prepared for sherpa (model + tokens), and bring the
 * eSpeak pronunciation dictionary of their language ([dict], e.g. "ru" → ru_dict) if it is not built in.
 */
data class VoiceInfo(
    val id: String,
    val female: Boolean,
    /** Model and tokens together. */
    val bytes: Long,
    val dict: String,
    val dictBytes: Long,
    val license: String,
    val nonCommercial: Boolean = false,
    /** Part of the app (in the APK's assets under this folder). */
    val assetDir: String? = null,
) {
    val locale: String get() = id.substringBefore('-')                    // de_DE
    val lang: String get() = locale.substringBefore('_')                  // de
    val country: String get() = locale.substringAfter('_')                // DE
    val speaker: String get() = id.split('-')[1].replace('_', ' ').replaceFirstChar { it.uppercase() }
    val quality: String get() = id.substringAfterLast('-')
    val builtIn get() = assetDir != null
    val source get() = "https://huggingface.co/csukuangfj/vits-piper-$id/resolve/main"
}

object Voices {
    private const val TAG = "StickKinoStimme"
    /** Dictionaries in the APK (see assets/espeak-ng-data). */
    val BUILT_IN_DICTS = setOf("de", "en")
    /** Kept free on the device besides a voice, so the system never runs completely full. */
    const val RESERVE = 100L * 1024 * 1024

    private fun V(id: String, female: Boolean, bytes: Long, dict: String, dictBytes: Long, license: String) =
        VoiceInfo(id, female, bytes, dict, dictBytes, license.removeSuffix(" (nicht kommerziell)"), license.endsWith("(nicht kommerziell)"))

    val THORSTEN = VoiceInfo("de_DE-thorsten-medium", false, 63_201_421L + 907, "de", 68_276L, "CC0", assetDir = "voice/thorsten-medium")

    /** Checked voices: per language women's and men's voices, the freest and clearest first. */
    val CATALOG: List<VoiceInfo> = listOf(
        THORSTEN,
        // same speaker, about a quarter less computing – for slower devices
        V("de_DE-thorsten-low", false, 63104653L + 907, "de", 68276L, "CC0"),
        V("de_DE-dii-high", true, 63154727L, "de", 68276L, "CC BY-NC-ND 4.0 (nicht kommerziell)"),
        V("de_DE-kerstin-low", true, 63105416L, "de", 68276L, "CC0"),
        V("de_DE-ramona-low", true, 63105416L, "de", 68276L, "M-AILABS"),
        V("en_US-lessac-medium", true, 63202346L, "en", 166944L, "Blizzard 2013 (Lessac)"),
        V("en_US-amy-medium", true, 63202346L, "en", 166944L, "siehe Quelle"),
        V("en_GB-alba-medium", true, 63202351L, "en", 166944L, "CC BY 4.0"),
        V("en_US-ryan-medium", false, 63202346L, "en", 166944L, "CC BY-NC-SA 4.0 (nicht kommerziell)"),
        V("en_GB-alan-medium", false, 63202351L, "en", 166944L, "Mycroft AI (nicht kommerziell)"),
        V("fr_FR-siwis-medium", true, 63202342L, "fr", 63727L, "CC BY 4.0"),
        V("fr_FR-tom-medium", false, 63512105L, "fr", 63727L, "AGPL v3"),
        V("es_AR-daniela-high", true, 113852833L, "es", 49252L, "CC BY-SA 4.0"),
        V("es_ES-davefx-medium", false, 63202329L, "es", 49252L, "CC0"),
        V("it_IT-paola-medium", true, 63512087L, "it", 152889L, "CC0"),
        V("it_IT-dii-high", true, 63154729L, "it", 152889L, "CC BY-NC-ND 4.0 (nicht kommerziell)"),
        V("it_IT-riccardo-x_low", false, 28131682L, "it", 152889L, "M-AILABS"),
        V("pt_BR-dii-high", true, 63512155L, "pt", 67817L, "CC BY-NC-ND 4.0 (nicht kommerziell)"),
        V("pt_PT-dii-high", true, 63512152L, "pt", 67817L, "CC BY-NC-ND 4.0 (nicht kommerziell)"),
        V("pt_BR-faber-medium", false, 63202335L, "pt", 67817L, "CC0"),
        V("pt_PT-tugao-medium", false, 63202379L, "pt", 67817L, "siehe Quelle"),
        V("nl_BE-nathalie-medium", true, 63202341L, "nl", 65979L, "CC0"),
        V("nl_NL-dii-high", true, 63154725L, "nl", 65979L, "CC BY-NC-ND 4.0 (nicht kommerziell)"),
        V("pl_PL-gosia-medium", true, 63202328L, "pl", 76730L, "CC0"),
        V("pl_PL-darkman-medium", false, 63202328L, "pl", 76730L, "CC0"),
        V("tr_TR-dfki-medium", false, 63202343L, "tr", 46793L, "CC BY-NC-SA 4.0 (nicht kommerziell)"),
        V("tr_TR-fahrettin-medium", false, 63202376L, "tr", 46793L, "siehe Quelle"),
        V("ru_RU-irina-medium", true, 63202321L, "ru", 8532392L, "unbekannt"),
        V("ru_RU-denis-medium", false, 63202329L, "ru", 8532392L, "CC0"),
        V("zh_CN-huayan-medium", true, 63202330L, "cmn", 1566335L, "unbekannt"),
    )

    fun byId(id: String?) = CATALOG.firstOrNull { it.id == id }

    fun dir(ctx: Context, v: VoiceInfo) = File(ctx.filesDir, "voices/${v.id}")
    fun installed(ctx: Context, v: VoiceInfo) = v.builtIn ||
        (File(dir(ctx, v), "model.onnx").isFile && File(dir(ctx, v), "tokens.txt").isFile)
    fun installedList(ctx: Context) = CATALOG.filter { installed(ctx, it) }
    fun languages(ctx: Context) = installedList(ctx).map { it.lang }.distinct()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("voice", Context.MODE_PRIVATE)
    /** The voice used for [lang]: the chosen one if it is installed, else the first installed. */
    fun forLang(ctx: Context, lang: String): VoiceInfo? {
        val all = installedList(ctx).filter { it.lang == lang }
        return all.firstOrNull { it.id == prefs(ctx).getString("voice_$lang", null) } ?: all.firstOrNull()
    }
    fun choose(ctx: Context, v: VoiceInfo) = prefs(ctx).edit().putString("voice_${v.lang}", v.id).apply()

    /** Space a download needs on the device (its files, its dictionary if missing, the reserve). */
    fun needed(ctx: Context, v: VoiceInfo) = v.bytes + (if (hasDict(ctx, v.dict)) 0 else v.dictBytes) + RESERVE
    fun freeBytes(ctx: Context) = runCatching { StatFs(ctx.filesDir.path).availableBytes }.getOrDefault(0L)
    fun usedBytes(ctx: Context) = File(ctx.filesDir, "voices").walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun hasDict(ctx: Context, dict: String) = dict in BUILT_IN_DICTS ||
        installedList(ctx).any { !it.builtIn && it.dict == dict && File(dir(ctx, it), "${dict}_dict").isFile }

    class NoSpace(val need: Long, val free: Long) : IOException("no space")

    /**
     * Downloads [v] (blocking). [progress] gets bytes done / total; [cancelled] is asked between
     * blocks. Files arrive as ".part" and only count once complete – a broken download leaves nothing.
     */
    fun download(ctx: Context, v: VoiceInfo, progress: (Long, Long) -> Unit, cancelled: () -> Boolean) {
        val need = needed(ctx, v); val free = freeBytes(ctx)
        if (free < need) throw NoSpace(need, free)
        val d = dir(ctx, v); d.mkdirs()
        val files = buildList {
            add("${v.id}.onnx" to "model.onnx")
            add("tokens.txt" to "tokens.txt")
            if (!hasDict(ctx, v.dict)) add("espeak-ng-data/${v.dict}_dict" to "${v.dict}_dict")
        }
        val total = v.bytes + (if (files.size > 2) v.dictBytes else 0)
        var done = 0L
        try {
            for ((remote, local) in files) {
                val part = File(d, "$local.part")
                fetch("${v.source}/$remote", part, cancelled) { n -> done += n; progress(done, total) }
                if (!part.renameTo(File(d, local))) throw IOException("rename $local")
            }
            Log.i(TAG, "downloaded ${v.id}: ${d.walkTopDown().filter { it.isFile }.sumOf { it.length() }} bytes")
        } catch (e: Exception) {
            d.deleteRecursively()
            throw e
        }
    }

    private fun fetch(url: String, to: File, cancelled: () -> Boolean, read: (Int) -> Unit) {
        var u = URL(url)
        repeat(5) {
            val c = (u.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = false
                setRequestProperty("User-Agent", "StickKinoStimme")
            }
            try {
                when (c.responseCode) {
                    in 300..399 -> { u = URL(u, c.getHeaderField("Location")); return@repeat }
                    200 -> {
                        c.inputStream.use { i ->
                            to.outputStream().use { o ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    if (cancelled()) throw InterruptedException("cancelled")
                                    val n = i.read(buf); if (n < 0) break
                                    o.write(buf, 0, n); read(n)
                                }
                            }
                        }
                        return
                    }
                    else -> throw IOException("HTTP ${c.responseCode}")
                }
            } finally { c.disconnect() }
        }
        throw IOException("too many redirects")
    }

    fun delete(ctx: Context, v: VoiceInfo) {
        if (v.builtIn) return
        PiperEngine.forget(v)
        dir(ctx, v).deleteRecursively()
    }

    /** Dictionaries of downloaded voices, to be placed in eSpeak's data folder. */
    fun downloadedDicts(ctx: Context): List<File> =
        installedList(ctx).filter { !it.builtIn }.map { File(dir(ctx, it), "${it.dict}_dict") }.filter { it.isFile }

    /** "deu" / "de" / "ger" → "de"; null if no voice language. */
    fun lang2(code: String?): String? {
        if (code.isNullOrEmpty()) return null
        val c = code.lowercase()
        if (c.length == 2) return c
        return when (c) {
            "ger" -> "de"; "fre" -> "fr"; "dut" -> "nl"; "chi", "cmn" -> "zh"
            else -> Locale.getAvailableLocales().firstOrNull { runCatching { it.isO3Language }.getOrNull() == c }?.language
        }?.let { if (it == "zh" || CATALOG.any { v -> v.lang == it }) it else null }
    }
}
