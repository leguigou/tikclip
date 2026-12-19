package fr.tikclip

import android.content.Context
import java.io.File
import java.util.Locale

/**
 * Espace occupé par TikClip et limite du cache des miniatures (comme le stockage de DigTube).
 * Les miniatures les moins récemment affichées sont supprimées en premier quand la limite est dépassée.
 */
internal object Storage {
    /** Limites proposées pour le cache des miniatures, en Mo. */
    val budgets = listOf(100 to "Réduite", 250 to "Normale", 500 to "Large", 1000 to "Maximale")
    const val DEFAULT_MB = 250

    fun covers(context: Context) = File(context.cacheDir, "covers")
    fun updates(context: Context) = File(context.cacheDir, "updates")

    /** Fichier d’une base SQLite avec ses fichiers de journal. */
    fun database(context: Context, name: String): Long {
        val db = context.getDatabasePath(name)
        return listOf("", "-wal", "-shm", "-journal").sumOf { File(db.path + it).length() }
    }

    fun size(file: File): Long = if (file.isDirectory) file.listFiles().orEmpty().sumOf(::size) else file.length()

    fun count(dir: File): Int = dir.listFiles()?.size ?: 0

    fun label(bytes: Long): String = when {
        bytes < 1024 -> "$bytes o"
        bytes < 1024L * 1024 -> "%.0f Ko".format(Locale.FRENCH, bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> "%.1f Mo".format(Locale.FRENCH, bytes / 1024.0 / 1024.0)
        else -> "%.2f Go".format(Locale.FRENCH, bytes / 1024.0 / 1024.0 / 1024.0)
    }

    /** Libellé d’une limite : « 250 Mo », « 1 Go ». */
    fun budget(mb: Int) = if (mb >= 1000) "${mb / 1000} Go" else "$mb Mo"

    fun budgetMb(context: Context) = Settings(context).coverBudgetMb

    /** Supprime les miniatures les plus anciennes jusqu’à repasser sous la limite. À appeler hors du fil principal. */
    @Synchronized
    fun trimCovers(context: Context): Long {
        val limit = budgetMb(context) * 1024L * 1024
        val files = covers(context).listFiles().orEmpty().filter { it.isFile }
        var total = files.sumOf { it.length() }
        var freed = 0L
        if (total <= limit) return 0
        for (file in files.sortedBy { it.lastModified() }) {
            if (total <= limit * 9 / 10) break
            val length = file.length()
            if (file.delete()) { total -= length; freed += length }
        }
        return freed
    }

    /** Une miniature relue depuis le disque redevient « récente » pour le nettoyage. */
    fun touch(file: File) {
        runCatching { file.setLastModified(System.currentTimeMillis()) }
    }
}
