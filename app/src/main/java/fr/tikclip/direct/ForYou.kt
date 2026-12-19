package fr.tikclip.direct

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Listes de vidéos lues par une page TikTok cachée : « Pour toi » ([FOR_YOU]), vidéos d’un hashtag ([tag]), recherche ([search])
 * ou vidéos similaires à une vidéo ([related]), avec la session du compte TikTok connecté.
 *
 * L’API de TikTok exige des signatures calculées par son propre code web : TikClip ouvre donc tiktok.com/foryou
 * dans une page invisible, avec la session de l’utilisateur, et récupère au passage les listes de vidéos que cette page
 * reçoit. Les vidéos ne sont pas lues dans la page cachée (son coupé, lecture bloquée) : seuls leurs liens sont gardés.
 */
@SuppressLint("SetJavaScriptEnabled")
internal class ForYou(private val activity:Activity, private val host:ViewGroup,
                      private val page:String = FOR_YOU, private val apis:List<String> = listOf("/api/recommend/item_list"),
                      private val exclude:String? = null) {
    private val links = LinkedBlockingQueue<String>()
    private val main = Handler(Looper.getMainLooper())
    private var web:WebView? = null
    @Volatile var received = 0
        private set

    private fun start() {
        if (web != null) return
        CookieManager.getInstance().setAcceptCookie(true)
        web = WebView(activity).apply {
            alpha = 0f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            isFocusable = false
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mediaPlaybackRequiresUserGesture = true
            settings.blockNetworkImage = true
            settings.userAgentString = UA
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view:WebView, r:WebResourceRequest) =
                    !(r.url.scheme == "https" && r.url.host.orEmpty().endsWith("tiktok.com"))
                override fun shouldInterceptRequest(view:WebView, r:WebResourceRequest):WebResourceResponse? {
                    val url = r.url.toString()
                    // La page cachée ne télécharge pas les vidéos : seulement les listes de recommandations.
                    val host = r.url.host.orEmpty()
                    if (url.contains("mime_type=video") || host.matches(Regex("""v\d+[-.].*""")) || r.url.path.orEmpty().endsWith(".mp4"))
                        return WebResourceResponse("text/plain", "utf-8", 404, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                    if (r.method != "GET" || r.url.host != "www.tiktok.com" || apis.none { r.url.path.orEmpty().startsWith(it) }) return null
                    return runCatching { relay(url, r.requestHeaders) }.getOrNull()
                }
                override fun onPageFinished(view:WebView, url:String) { mute() }
            }
        }
        // La page doit avoir une taille pour charger son fil ; elle reste transparente derrière la vidéo.
        host.addView(web, 0, ViewGroup.LayoutParams(-1, -1))
        web!!.loadUrl(page)
    }

    /** Refait la requête signée par la page avec la session, lit la liste de vidéos, puis la rend à la page. */
    private fun relay(url:String, headers:Map<String,String>):WebResourceResponse {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000; conn.readTimeout = 10000
            headers.forEach { (k,v) -> if (!k.equals("Accept-Encoding",true) && !k.equals("Cookie",true)) conn.setRequestProperty(k,v) }
            conn.setRequestProperty("User-Agent", UA)
            CookieManager.getInstance().getCookie(url)?.let { conn.setRequestProperty("Cookie", it) }
            val code = conn.responseCode
            conn.headerFields["Set-Cookie"]?.forEach { CookieManager.getInstance().setCookie("https://www.tiktok.com", it) }
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
            if (code == 200) parse(String(body))
            return WebResourceResponse("application/json", "utf-8", code, conn.responseMessage ?: "OK",
                mapOf("Content-Type" to "application/json; charset=utf-8"), ByteArrayInputStream(body))
        } finally { conn.disconnect() }
    }

    private fun parse(text:String) {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return
        // « Pour toi », hashtags et similaires : itemList ; recherche : item_list, ou data[].item (onglet Meilleurs).
        val list = json.optJSONArray("itemList") ?: json.optJSONArray("item_list")
        val items = list?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
            ?: json.optJSONArray("data")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optJSONObject("item") } }
            ?: return
        for (item in items) {
            val id = item.optString("id")
            val name = item.optJSONObject("author")?.optString("uniqueId").orEmpty()
            if (id == exclude || item.has("imagePost") || !id.matches(Regex("""\d{15,20}""")) || !name.matches(Regex("""[\w.-]{1,24}"""))) continue
            Covers.put(id,item.optJSONObject("video")?.optString("cover")?.ifEmpty { null },item.optString("desc"),
                item.optJSONObject("stats")?.optLong("playCount"))
            links.offer("https://www.tiktok.com/@$name/video/$id")
            received++
        }
    }

    /** Coupe le son et met en pause les vidéos de la page cachée. */
    private fun mute() {
        web?.evaluateJavascript("document.querySelectorAll('video').forEach(v=>{v.muted=true;v.pause();});", null)
    }

    /** Fait défiler la page cachée pour qu’elle demande la suite de ses recommandations. */
    private fun nudge() {
        web?.evaluateJavascript("""
            (function(){
              document.querySelectorAll('video').forEach(v=>{v.muted=true;v.pause();});
              var c=document.querySelector('[data-e2e="recommend-list-item-container"]')||document.scrollingElement;
              window.scrollBy(0,window.innerHeight*4);
              document.querySelectorAll('*').forEach(function(e){ if(e.scrollHeight>e.clientHeight+200 && getComputedStyle(e).overflowY!='visible') e.scrollTop+=e.clientHeight*4; });
              document.dispatchEvent(new KeyboardEvent('keydown',{key:'ArrowDown',keyCode:40,bubbles:true}));
            })();""".trimIndent(), null)
    }

    /**
     * Jusqu’à [count] liens de recommandations, en attendant au plus [timeoutMs] (appel hors du fil principal).
     * Liste vide si TikTok n’a rien envoyé : l’appelant revient alors au fil public.
     */
    fun take(count:Int, timeoutMs:Long):List<String> {
        main.post { start(); nudge() }
        val out = ArrayList<String>()
        val end = System.currentTimeMillis() + timeoutMs
        var lastNudge = System.currentTimeMillis()
        while (out.size < count) {
            val left = end - System.currentTimeMillis()
            if (left <= 0) break
            val link = links.poll(minOf(left, 1500), TimeUnit.MILLISECONDS)
            if (link != null) { out += link; continue }
            if (out.isNotEmpty() && links.isEmpty() && System.currentTimeMillis() - lastNudge > 1500) break
            if (System.currentTimeMillis() - lastNudge > 2500) { lastNudge = System.currentTimeMillis(); main.post { nudge() } }
        }
        while (out.size < count) out += links.poll() ?: break
        return out
    }

    fun close() {
        main.post {
            web?.let { host.removeView(it); it.destroy() }
            web = null
        }
        links.clear()
    }

    companion object {
        const val FOR_YOU = "https://www.tiktok.com/foryou?lang=fr"
        /** Vidéos d’un hashtag (sans le #). */
        fun tag(activity:Activity, host:ViewGroup, name:String) = ForYou(activity, host,
            "https://www.tiktok.com/tag/${android.net.Uri.encode(name)}?lang=fr", listOf("/api/challenge/item_list"))
        /** Résultats de la recherche de vidéos TikTok pour des mots-clés. */
        fun search(activity:Activity, host:ViewGroup, query:String) = ForYou(activity, host,
            "https://www.tiktok.com/search/video?q=${android.net.Uri.encode(query)}&lang=fr",
            listOf("/api/search/item/full", "/api/search/video/full", "/api/search/general/full"))
        /** Vidéos que TikTok juge proches de [url] (liste « Vous pourriez aimer » de la page de la vidéo). */
        fun related(activity:Activity, host:ViewGroup, url:String) = ForYou(activity, host, "$url?lang=fr",
            listOf("/api/related/item_list", "/api/recommend/item_list"), url.substringAfterLast('/'))
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
