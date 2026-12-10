package de.stickkino.voice

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A short record of what the speech output did (languages asked for, voices loaded, failures),
 * kept in a file and shown under "Diagnose" – on devices without developer access the only way to
 * see why a voice stays silent.
 */
object Events {
    private const val MAX = 40
    private val fmt = SimpleDateFormat("dd.MM. HH:mm:ss", Locale.GERMANY)

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, "events.txt")

    @Synchronized
    fun add(ctx: Context, what: String) {
        Log.i("StickKinoStimme", what)
        runCatching {
            val f = file(ctx)
            val lines = (if (f.isFile) f.readLines() else emptyList()) + "${fmt.format(Date())}  $what"
            f.writeText(lines.takeLast(MAX).joinToString("\n"))
        }
    }

    /** Newest first. */
    @Synchronized
    fun list(ctx: Context): List<String> = runCatching { file(ctx).readLines().reversed() }.getOrDefault(emptyList())
}
