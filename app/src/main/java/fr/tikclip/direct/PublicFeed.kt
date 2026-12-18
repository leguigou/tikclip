package fr.tikclip.direct

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal object PublicFeed {
    private const val base = "https://www.tiktok.com"
    private val handle = Regex("""(?:https://(?:www\.)?tiktok\.com/@|@)?([a-zA-Z0-9._]{1,24})/?(?:\?[^\s]*)?""")
    private val anchor = Regex("""href=["'](?:https://www\.tiktok\.com)?/@([\w.-]+)/video/(\d{15,20})[?'"#/]""")
    private val state = Regex("""<script[^>]*id="__UNIVERSAL_DATA_FOR_REHYDRATION__"[^>]*>""")
    private val defaults = listOf("zachking","duolingo","redbull","nba","natgeo","artefr","brutofficiel",
        "hugodecrypte","lemondefr","nasa","fifaworldcup","gopro","paris2024","olympics","netflixfr",
        "louvre","psg","realmadrid","guinnessworldrecords","mrbeast","tiktok","chefclub","amaritalia")

    fun accounts(text:String):List<String> = text.trim().split(Regex("""[\s,;]+"""))
        .filter { it.isNotEmpty() }.map {
            val name = requireNotNull(handle.matchEntire(it)).groupValues[1].lowercase()
            require(!name.endsWith('.') && ".." !in name)
            name
        }.distinct().also { require(it.size <= 50) }

    fun sources(accounts:List<String>) =
        if (accounts.isEmpty()) listOf("") + defaults.shuffled() else accounts.shuffled()

    fun profile(html:String, name:String) = anchor.findAll(html)
        .filter { it.groupValues[1].equals(name,true) }
        .map { "$base/@$name/video/" + it.groupValues[2] }.distinct().take(24).toList()

    private fun discovery(html:String):List<String> {
        val start = state.find(html)?.range?.last?.plus(1) ?: return emptyList()
        val items = JSONObject(html.substring(start,html.indexOf("</script>",start)))
            .getJSONObject("__DEFAULT_SCOPE__").getJSONObject("webapp.foryou.video").getJSONArray("itemList")
        return buildList {
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val name = item.optJSONObject("author")?.optString("uniqueId") ?: continue
                val id = item.optString("id")
                if (item.has("imagePost") || !name.matches(Regex("""[\w.-]{1,24}""")) ||
                    !id.matches(Regex("""\d{15,20}"""))) continue
                add("$base/@$name/video/$id")
            }
        }
    }

    fun fetch(name:String):List<String> {
        val path = if (name.isEmpty()) "/foryou?lang=fr" else "/embed/@$name"
        val conn = URL(base + path).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 5000
            conn.readTimeout = 6000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Accept-Language","fr-FR,fr;q=0.9")
            check(conn.responseCode == 200)
            val html = conn.inputStream.bufferedReader().use { reader ->
                val data = CharArray(1_000_000)
                var n = 0
                while (n < data.size) {
                    val count = reader.read(data,n,data.size-n)
                    if (count < 0) break
                    n += count
                }
                String(data,0,n)
            }
            if (name.isEmpty()) discovery(html) else profile(html,name)
        } finally { conn.disconnect() }
    }
}
