package fr.tikclip.direct

import android.content.Context
import java.util.Locale

/**
 * Goûts notés sur le téléphone pour enrichir « Pour toi » : vidéos aimées ou regardées jusqu’au bout (graines)
 * et hashtags de leurs légendes. Rien n’est envoyé ailleurs qu’à TikTok, au moment de demander des vidéos proches.
 */
internal class Mixer(context:Context) {
    private val prefs = context.applicationContext.getSharedPreferences("mix", Context.MODE_PRIVATE)
    private var turn = prefs.getInt("turn", 0)

    /** Source à explorer : vidéos similaires à une vidéo, ou vidéos d’un hashtag. */
    sealed class Source {
        data class Related(val url:String) : Source()
        data class Tag(val name:String) : Source()
    }

    @Synchronized fun seeds():List<String> = prefs.getString("seeds", "").orEmpty().lines().filter { it.isNotBlank() }

    @Synchronized fun tagCounts():Map<String,Int> = prefs.getString("tags", "").orEmpty().lines().mapNotNull { line ->
        val (name, count) = line.split('\t').takeIf { it.size == 2 } ?: return@mapNotNull null
        count.toIntOrNull()?.let { name to it }
    }.toMap()

    /** Vidéo aimée ([weight] 2) ou vue jusqu’au bout ([weight] 1) : elle et ses hashtags servent aux prochains mélanges. */
    @Synchronized fun seed(url:String, text:String?, weight:Int) {
        if (!url.matches(Regex("""https://www\.tiktok\.com/@[\w.-]+/video/\d{15,20}"""))) return
        val seeds = (listOf(url) + seeds().filter { it != url }).take(MAX_SEEDS)
        val counts = tagCounts().toMutableMap()
        tags(text).forEach { counts[it] = (counts[it] ?: 0) + weight }
        val kept = counts.entries.sortedByDescending { it.value }.take(MAX_TAGS)
        prefs.edit()
            .putString("seeds", seeds.joinToString("\n"))
            .putString("tags", kept.joinToString("\n") { "${it.key}\t${it.value}" })
            .apply()
    }

    /** Prochaine source, en alternant vidéos similaires (graines récentes d’abord) et hashtags préférés. */
    @Synchronized fun next(blocked:Set<String> = emptySet()):Source? {
        val seeds = seeds().filter { it.substringAfter("/@").substringBefore("/").lowercase() !in blocked }
        val top = tagCounts().entries.sortedByDescending { it.value }.take(6).map { it.key }
        if (seeds.isEmpty() && top.isEmpty()) return null
        val n = turn++
        prefs.edit().putInt("turn", turn).apply()
        val useTag = top.isNotEmpty() && (seeds.isEmpty() || n % 2 == 1)
        return if (useTag) Source.Tag(top[(n / 2) % top.size]) else Source.Related(seeds[(n / 2) % minOf(seeds.size, 8)])
    }

    /** Profil masqué : ses vidéos ne servent plus de référence. */
    @Synchronized fun forget(author:String) {
        val kept = seeds().filter { !it.substringAfter("/@").substringBefore("/").equals(author, true) }
        prefs.edit().putString("seeds", kept.joinToString("\n")).apply()
    }

    @Synchronized fun clear() = prefs.edit().clear().apply()

    companion object {
        private const val MAX_SEEDS = 30
        private const val MAX_TAGS = 40
        /** Hashtags trop génériques pour dire quelque chose des goûts. */
        private val GENERIC = setOf("fyp", "fy", "foryou", "foryoupage", "fypシ", "fypage", "pourtoi", "pourtoii", "viral", "trending",
            "tiktok", "xyzbca", "parati", "explore", "explorepage", "capcut", "fyppppppppppppppppppppppp", "pov")

        /** Hashtags d’une légende, en minuscules, sans le #. */
        fun tags(text:String?):List<String> = Regex("""#(?=[\p{N}_]*\p{L})([\p{L}\p{N}_]{2,40})""").findAll(text.orEmpty())
            .map { it.groupValues[1].lowercase(Locale.ROOT) }
            .filter { it !in GENERIC && !it.startsWith("fyp") }
            .distinct().toList()
    }
}
