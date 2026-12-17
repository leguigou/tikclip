package fr.tikclip.feed

import android.os.SystemClock
import java.io.File
import java.util.concurrent.Executors

class Metrics(dir: File) {
    private val file = File(dir, "tikclip.csv")
    private val session = System.currentTimeMillis()
    var start = SystemClock.elapsedRealtime()
    var video = ""
    var count = 0
    var failures = 0
    var total = 0L
    var first: Long? = null

    fun reset(id: String) {
        video = id
        start = SystemClock.elapsedRealtime()
        count = 0
        failures = 0
        total = 0
        first = null
        log("open")
    }

    fun elapsed() = SystemClock.elapsedRealtime() - start
    fun summary() = "Lecture signalée : ${first?.let { "$it ms" } ?: "—"}\n" +
        "Copies réussies : $count · Échecs : $failures\n" +
        "Durée moyenne de copie : ${if (count > 0) total / count else 0} ms"

    fun log(event: String) {
        val row = "$session,${System.currentTimeMillis()},$video,$event,${elapsed()},${first ?: ""},$count,$failures,$total\n"
        io.execute {
            runCatching {
                if (file.length() > 2_000_000) file.renameTo(File(file.parentFile, "previous.csv"))
                if (file.length() == 0L) file.writeText("session,epoch_ms,video,event,elapsed_ms,playing_ms,copies,errors,copy_total_ms\n")
                file.appendText(row)
            }.onFailure { android.util.Log.e("TikClip", "CSV", it) }
        }
    }

    fun export(write: (File) -> Unit) = io.execute { write(file) }
    companion object { private val io = Executors.newSingleThreadExecutor() }
}
