package fr.tikclip.feed

import java.net.HttpURLConnection
import java.net.URI

object Links {
    private val url = Regex("""https://(?:www\.|m\.|vm\.|vt\.)?tiktok\.com/[^\s<>"']+""", RegexOption.IGNORE_CASE)
    private val path = Regex("""/(?:@[\w.-]+/video|player/v1|v)/(\d{15,20})(?:\.html)?/?""")
    fun extract(text: String) = url.findAll(text.take(16384)).map { it.value.trimEnd('.', ',', ')') }.distinct().take(12).toList()

    fun id(link: String): String? {
        if (!url.matches(link)) return null
        return path.matchEntire(link.substringBefore('?').substringBefore('#').substringAfter(".com/").let { "/$it" })
            ?.groupValues?.get(1)
    }

    fun resolve(link: String): String? = resolveVideo(link)?.first

    fun resolveVideo(link: String): Pair<String, String?>? {
        fun video(value: String): Pair<String, String?>? {
            val number = id(value) ?: return null
            val path = URI(value).rawPath
            val page = if (path.startsWith("/@")) "https://www.tiktok.com" + path.trimEnd('/') else null
            return number to page
        }
        var current = link
        repeat(5) {
            if (!url.matches(current)) return null
            video(current)?.let { return it }
            val uri = URI(current)
            val conn = uri.toURL().openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 4000
                conn.readTimeout = 4000
                if (conn.responseCode !in 300..399) return null
                current = uri.resolve(conn.getHeaderField("Location") ?: return null).toString()
            } finally { conn.disconnect() }
        }
        return video(current)
    }
}
