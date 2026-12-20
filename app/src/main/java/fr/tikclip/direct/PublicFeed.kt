package fr.tikclip.direct

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Profil public trouvé par la recherche : informations facultatives, selon ce que la page TikTok expose. */
internal data class Profile(val name:String, val title:String?, val avatar:String?, val followers:Long?, val videos:List<String>)

/** TikTok a répondu, mais sans montrer ce profil (compte privé, restreint, introuvable ou pseudo différent). */
internal class NotPublic(val code:Int) : Exception("not_public_$code")

/** Réponse HTTP inattendue de TikTok. */
internal class HttpStatus(val code:Int) : java.io.IOException("http_$code")

internal object PublicFeed {
    private const val base = "https://www.tiktok.com"
    private val handle = Regex("""(?:https://(?:www\.)?tiktok\.com/@|@)?([a-zA-Z0-9._]{1,24})/?(?:\?[^\s]*)?""")
    private val anchor = Regex("""href=["'](?:https://www\.tiktok\.com)?/@([\w.-]+)/video/(\d{15,20})[?'"#/]""")
    private val state = Regex("""<script[^>]*id="__UNIVERSAL_DATA_FOR_REHYDRATION__"[^>]*>""")
    /** Serveurs d’images de TikTok : tiktokcdn.com et ses variantes régionales (tiktokcdn-eu.com, tiktokcdn-us.com…). */
    private val cdn = Regex("""\.tiktokcdn(-[a-z]{2,4})?\.com$""")
    private val defaults = listOf("zachking","duolingo","redbull","nba","natgeo","artefr","brutofficiel",
        "hugodecrypte","lemondefr","nasa","fifaworldcup","gopro","paris2024","olympics","netflixfr",
        "louvre","psg","realmadrid","guinnessworldrecords","mrbeast","tiktok","chefclub","amaritalia")

    fun accounts(text:String):List<String> = text.trim().split(Regex("""[\s,;]+"""))
        .filter { it.isNotEmpty() }.map {
            val name = requireNotNull(handle.matchEntire(it)).groupValues[1].lowercase()
            // TikTok accepte les points consécutifs (ex. « hey..465 ») mais pas un point final.
            require(!name.endsWith('.'))
            name
        }.distinct()

    /** Comptes publics proposés dans la recherche (les mêmes que ceux du fil Découvrir). */
    val ideas get() = defaults

    /** Pseudo valide tiré d’une saisie (« @nom », « nom » ou lien de profil), sinon null. */
    fun handle(text:String):String? = runCatching { accounts(text).singleOrNull() }.getOrNull()

    private fun field(html:String, key:String):String? {
        val raw = Regex(""""$key":"((?:[^"\\]|\\.)*)"""").find(html)?.groupValues?.get(1) ?: return null
        return unescape(raw).trim().takeIf { it.isNotEmpty() }
    }

    /** Décode les échappements d’une chaîne JSON sans dépendre d’org.json, absent des tests unitaires. */
    internal fun unescape(raw:String):String = buildString {
        var i = 0
        while (i < raw.length) {
            val c = raw[i++]
            if (c != '\\' || i >= raw.length) { append(c); continue }
            when (val e = raw[i++]) {
                'u' -> if (i + 4 <= raw.length) { raw.substring(i,i+4).toIntOrNull(16)?.let { append(it.toChar()) }; i += 4 }
                'n', 'r', 't' -> append(' ')
                else -> append(e)
            }
        }
    }

    /** Lit le nom affiché, la photo et le nombre d’abonnés quand la page les contient. */
    fun details(html:String, name:String):Profile {
        // La page /embed expose « avatarThumbUrl » ; les pages de profil, « avatarLarger » ou « avatarThumb ».
        val avatar = (field(html,"avatarLarger") ?: field(html,"avatarMedium") ?: field(html,"avatarThumbUrl") ?: field(html,"avatarThumb"))
            ?.takeIf { url -> runCatching { URL(url) }.getOrNull()?.let { it.protocol == "https" &&
                (cdn.containsMatchIn(it.host) || it.host.endsWith(".tiktok.com")) } == true }
        val followers = Regex(""""followerCount":(\d{1,12})""").find(html)?.groupValues?.get(1)?.toLongOrNull()
        return Profile(name, field(html,"nickname")?.take(60), avatar, followers, profile(html,name))
    }

    /** Recherche d’un compte : page publique du profil, sans connexion. */
    fun lookup(name:String, foreground:Boolean = false):Profile = Gate.call(foreground) { lookupNow(name) }

    private fun lookupNow(name:String):Profile {
        val embed = try { details(download("/embed/@$name"),name) } catch (e:HttpStatus) {
            if (e.code !in 400..499) throw e
            null
        }
        if (embed != null && (embed.videos.isNotEmpty() || embed.title != null)) return embed
        // La page d’intégration refuse certains comptes : la page du profil dit s’il existe et s’il est public.
        val page = try { download("/@$name") } catch (e:HttpStatus) { throw NotPublic(e.code) }
        val status = userStatus(page)
        if (status != 0) throw NotPublic(status ?: -1)
        return details(page,name).let { it.copy(videos = embed?.videos.orEmpty().ifEmpty { it.videos }) }
    }

    /** Code de « webapp.user-detail » sur la page d’un profil : 0 quand TikTok montre le profil. */
    internal fun userStatus(html:String):Int? {
        val start = html.indexOf("\"webapp.user-detail\"").takeIf { it >= 0 } ?: return null
        return Regex(""""statusCode":(-?\d+)""").find(html,start)?.groupValues?.get(1)?.toIntOrNull()
    }

    fun sources(accounts:List<String>) =
        if (accounts.isEmpty()) listOf("") + defaults.shuffled() else accounts.shuffled()

    /** Note les miniatures de la page d’un compte (données __FRONTITY_CONNECT_STATE__). */
    private fun embedCovers(html:String, name:String) = runCatching {
        val start = html.indexOf("id=\"__FRONTITY_CONNECT_STATE__\"").takeIf { it >= 0 } ?: return@runCatching
        val open = html.indexOf('>',start)+1
        val list = JSONObject(html.substring(open,html.indexOf("</script>",open))).getJSONObject("source").getJSONObject("data")
            .getJSONObject("/embed/@$name").getJSONArray("videoList")
        for (i in 0 until list.length()) {
            val v = list.getJSONObject(i)
            Covers.put(v.optString("id"),v.optString("coverUrl").ifEmpty { null },v.optString("desc"),v.optString("playCount").toLongOrNull())
        }
    }

    fun profile(html:String, name:String):List<String> {
        embedCovers(html,name)
        return anchor.findAll(html)
            .filter { it.groupValues[1].equals(name,true) }
            .map { "$base/@$name/video/" + it.groupValues[2] }.distinct().take(24).toList()
    }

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
                Covers.put(id,item.optJSONObject("video")?.optString("cover")?.ifEmpty { null },item.optString("desc"),
                    item.optJSONObject("stats")?.optLong("playCount"))
                add("$base/@$name/video/$id")
            }
        }
    }

    /** En-tête Cookie de la session TikTok (voir TikTokAccount), ou null : lecture anonyme. */
    @Volatile var cookie:String? = null

    /** [foreground] : demandé par l’utilisateur (fil en cours) ; sinon requête d’arrière-plan régulée par [Gate]. */
    fun fetch(name:String, foreground:Boolean = true):List<String> {
        val html = Gate.call(foreground) { download(if (name.isEmpty()) "/foryou?lang=fr" else "/embed/@$name") }
        return if (name.isEmpty()) discovery(html) else profile(html,name)
    }

    private fun download(path:String):String {
        val conn = URL(base + path).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 5000
            conn.readTimeout = 6000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Accept-Language","fr-FR,fr;q=0.9")
            // Session TikTok de l’utilisateur s’il s’est connecté : profils réservés aux abonnés ou aux adultes.
            cookie?.let { conn.setRequestProperty("Cookie",it) }
            if (conn.responseCode != 200) throw HttpStatus(conn.responseCode)
            conn.inputStream.bufferedReader().use { reader ->
                val data = CharArray(1_000_000)
                var n = 0
                while (n < data.size) {
                    val count = reader.read(data,n,data.size-n)
                    if (count < 0) break
                    n += count
                }
                String(data,0,n)
            }
        } finally { conn.disconnect() }
    }
}
